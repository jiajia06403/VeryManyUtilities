package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilites.VeryManyUtilitesAddon
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.potion.PotionType
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.BoundingBox
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

/**
 * 锥刺管理器：维护已加载的 [SpikesBlock]，按配置的间隔对触碰锥刺的活体造成周期伤害，
 * 并处理各类型的 ExU2 特殊效果（木锥刺不杀生、金锥刺掉经验、钻石锥刺掉玩家击杀限定掉落、
 * 创造锥刺秒杀且无掉落）。
 *
 * - 触碰判定与 ExU2 一致：实体碰撞箱接触锥刺方块（底座面除外）即触发，站在顶面或撞到侧面都算；
 * - 伤害使用无攻击者的 [DamageType.CACTUS] 伤害来源（无击退、受护甲与抗性减免，死亡信息为“被刺死”）；
 * - 物理方块为不可见的 [Material.BARRIER]，生存模式下由 [onBlockDamage] 放行破坏（创造锥刺除外）。
 */
object SpikesManager : Listener {

    /** 当前已加载的锥刺方块。 */
    private val activeBlocks = ConcurrentHashMap.newKeySet<SpikesBlock>()

    /** 本次伤害即将击杀的实体 -> 造成伤害的锥刺类型；在 [EntityDeathEvent] 中同步消费。 */
    private val pendingKills = HashMap<UUID, SpikeType>()

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        task = null
        activeBlocks.clear()
        pendingKills.clear()
        // 兼容 /reload 或热启用：把已经加载的锥刺方块纳入管理。
        BlockStorage.loadedRebarBlocks.filterIsInstance<SpikesBlock>().forEach(activeBlocks::add)

        plugin.server.pluginManager.registerEvents(this, plugin)

        val interval = SpikesConfig.settings.intervalTicks
        task = plugin.server.scheduler.runTaskTimer(
            plugin,
            Runnable { applySpikeDamage() },
            interval,
            interval,
        )
    }

    fun shutdown() {
        task?.cancel()
        task = null
        activeBlocks.clear()
        pendingKills.clear()
    }

    // ---- 锥刺方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.add(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.add(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.remove(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.remove(block)
    }

    /**
     * 物理方块是硬度为 -1 的屏障；生存模式下客户端仍会发送挖掘开始包并触发 [BlockDamageEvent]。
     * 在这里把可破坏的锥刺标记为瞬间破坏，服务端随后走正常的 BlockBreakEvent / Rebar 掉落流程。
     * 创造锥刺保持不可破坏（与原版 ExU2 一致），仅创造模式玩家可瞬间破坏。
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onBlockDamage(event: BlockDamageEvent) {
        val spikes = BlockStorage.get(event.block) as? SpikesBlock ?: return
        if (!spikes.type.breakableInSurvival) return
        event.isInstaBreak = true
    }

    // ---- 周期伤害 ----

    private fun applySpikeDamage() {
        if (activeBlocks.isEmpty()) return
        val settings = SpikesConfig.settings

        for (spikes in activeBlocks) {
            if (!spikes.isChunkLoaded) continue
            val block = spikes.block
            if (block.type != Material.BARRIER) continue

            val type = spikes.type
            val damage = settings.damage(type)
            if (damage <= 0.0) continue

            val world = block.world
            val box = BoundingBox(
                block.x.toDouble(), block.y.toDouble(), block.z.toDouble(),
                block.x + 1.0, block.y + 1.0, block.z + 1.0,
            )
            val center = Location(world, block.x + 0.5, block.y + 0.5, block.z + 0.5)
            val entities = world.getNearbyLivingEntities(center, SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS)
            var damagedAny = false

            for (entity in entities) {
                if (!touchesSpike(entity, box, spikes.apex)) continue
                if (!canBeDamaged(entity)) continue
                if (hurtEntity(entity, type, damage, center)) damagedAny = true
            }

            if (!damagedAny) continue
            if (settings.particle) {
                world.spawnParticle(
                    Particle.CRIT,
                    block.x + 0.5, block.y + 0.75, block.z + 0.5,
                    5, 0.22, 0.18, 0.22, 0.05,
                )
            }
            if (settings.sound) {
                world.playSound(
                    center,
                    Sound.BLOCK_POINTED_DRIPSTONE_HIT,
                    SoundCategory.BLOCKS,
                    0.7f,
                    1.25f,
                )
            }
        }
    }

    /** 对单个实体结算一次锥刺伤害，返回是否成功造成伤害。 */
    private fun hurtEntity(
        entity: LivingEntity,
        type: SpikeType,
        configuredDamage: Double,
        center: Location,
    ): Boolean {
        val health = entity.health
        if (health <= 0.0) return false

        var amount = configuredDamage
        if (type.special == SpikeSpecial.WOODEN) {
            // ExU2 木锥刺：生命值只剩 1 点（半颗心）时不再受伤；否则伤害只削到 1 点，不会杀死生物。
            if (health <= 1.0) return false
            amount = minOf(amount, health - 1.0)
            if (amount <= 0.0) return false
        }

        // 默认受伤冷却为 20 tick；把冷却压到 10 tick 以内，保证配置的间隔（默认 10 tick = 0.5 秒）
        // 每次都能稳定生效，而不是被原版无敌帧吞掉。
        if (entity.noDamageTicks > DAMAGE_COOLDOWN_TICKS) {
            entity.noDamageTicks = DAMAGE_COOLDOWN_TICKS
        }

        val source = DamageSource.builder(DamageType.CACTUS)
            .withDamageLocation(center)
            .build()

        val id = entity.uniqueId
        pendingKills[id] = type
        try {
            if (type == SpikeType.CREATIVE) {
                // 与 ExU2 一致：最多尝试 100 次高额伤害；被抗性提升 V 等完全免疫时第一次就会失败并停止。
                var hit = false
                for (attempt in 0 until CREATIVE_HIT_ATTEMPTS) {
                    if (entity.isDead || !entity.isValid) break
                    if (!entity.damage(amount, source)) break
                    hit = true
                }
                return hit
            }

            val healthBefore = entity.health
            val noDamageTicksBefore = entity.noDamageTicks
            entity.damage(amount, source)
            return entity.health < healthBefore || entity.noDamageTicks > noDamageTicksBefore
        } finally {
            pendingKills.remove(id)
        }
    }

    /**
     * 触碰判定：实体碰撞箱与方块范围（外扩 [CONTACT_EPSILON]，近似 ExU2 碰撞箱内缩 1/32 的效果）
     * 相交，且不是只在底座面（锥尖的反方向面）一侧接触。站在顶面或撞到侧面都算触碰。
     */
    private fun touchesSpike(entity: LivingEntity, blockBox: BoundingBox, apex: BlockFace): Boolean {
        val entityBox = entity.boundingBox
        val expanded = blockBox.clone().expand(CONTACT_EPSILON)
        if (!expanded.overlaps(entityBox)) return false

        return when (apex.oppositeFace) {
            BlockFace.DOWN -> entityBox.maxY > blockBox.minY + CONTACT_EPSILON
            BlockFace.UP -> entityBox.minY < blockBox.maxY - CONTACT_EPSILON
            BlockFace.NORTH -> entityBox.minZ < blockBox.maxZ - CONTACT_EPSILON
            BlockFace.SOUTH -> entityBox.maxZ > blockBox.minZ + CONTACT_EPSILON
            BlockFace.WEST -> entityBox.maxX > blockBox.minX + CONTACT_EPSILON
            BlockFace.EAST -> entityBox.minX < blockBox.maxX - CONTACT_EPSILON
            else -> true
        }
    }

    private fun canBeDamaged(entity: LivingEntity): Boolean {
        if (entity.isDead || !entity.isValid) return false
        if (entity is Player) {
            if (!entity.isOnline) return false
            val mode = entity.gameMode
            if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return false
        }
        return true
    }

    // ---- 击杀特判（金锥刺经验 / 钻石锥刺掉落 / 创造锥刺无掉落）----

    @EventHandler(priority = EventPriority.NORMAL)
    fun onEntityDeath(event: EntityDeathEvent) {
        val type = pendingKills.remove(event.entity.uniqueId) ?: return
        when (type.special) {
            SpikeSpecial.GOLDEN_XP -> {
                val xp = experienceReward(event.entity)
                if (xp > event.droppedExp) event.droppedExp = xp
            }

            SpikeSpecial.DIAMOND_LOOT -> {
                addPlayerOnlyDrops(event.entity, event)
                event.droppedExp = 0
            }

            SpikeSpecial.CREATIVE -> {
                event.drops.clear()
                event.droppedExp = 0
                val location = event.entity.location
                event.entity.world.spawnParticle(
                    Particle.EXPLOSION_EMITTER,
                    location,
                    1,
                    0.0, 0.0, 0.0,
                    0.0,
                )
            }

            SpikeSpecial.WOODEN, SpikeSpecial.NONE -> {}
        }
    }

    /** 读取实体原版的击杀经验（通过服务端 `getExperienceReward`；失败时退回常见生物表）。 */
    private fun experienceReward(entity: LivingEntity): Int {
        val reflected = runCatching {
            val handle = entity.javaClass.getMethod("getHandle").invoke(entity)
            val level = entity.world.javaClass.getMethod("getHandle").invoke(entity.world)
            val method = handle.javaClass.methods.firstOrNull {
                (it.name == "getExperienceReward" || it.name == "getExpReward") && it.parameterCount == 2
            } ?: return@runCatching null
            (method.invoke(handle, level, null as Any?) as? Number)?.toInt()
        }.getOrNull()
        if (reflected != null) return reflected.coerceAtLeast(0)
        return FALLBACK_XP[entity.type] ?: 0
    }

    /**
     * 钻石锥刺：补发原版战利品表中带 `killed_by_player` 条件的掉落（普通击杀不会掉落的部分）。
     * 覆盖当前版本原版生物的主要玩家击杀限定掉落；未列出的生物只保留普通掉落。
     */
    private fun addPlayerOnlyDrops(entity: LivingEntity, event: EntityDeathEvent) {
        val bonuses = PLAYER_ONLY_DROPS[entity.type] ?: return
        val random = ThreadLocalRandom.current()
        for (drop in bonuses) {
            if (drop.chance < 1.0 && random.nextDouble() >= drop.chance) continue
            val count = if (drop.min == drop.max) drop.min else random.nextInt(drop.min, drop.max + 1)
            if (count <= 0) continue
            val stack = ItemStack.of(drop.material, count)
            if (drop.potion != null) {
                stack.editMeta { meta -> (meta as? PotionMeta)?.setBasePotionType(drop.potion) }
            }
            event.drops.add(stack)
        }
    }

    private data class BonusDrop(
        val material: Material,
        val chance: Double,
        val min: Int = 1,
        val max: Int = 1,
        val potion: PotionType? = null,
    )

    private val ZOMBIE_RARE_DROPS = listOf(
        BonusDrop(Material.IRON_INGOT, 0.025 / 3.0),
        BonusDrop(Material.CARROT, 0.025 / 3.0),
        BonusDrop(Material.POTATO, 0.025 / 3.0),
    )

    /** 原版战利品表中仅玩家击杀才会掉落的额外战利品（无抢夺附魔时的概率）。 */
    private val PLAYER_ONLY_DROPS: Map<EntityType, List<BonusDrop>> = mapOf(
        EntityType.BLAZE to listOf(BonusDrop(Material.BLAZE_ROD, 0.5)),
        EntityType.BREEZE to listOf(BonusDrop(Material.BREEZE_ROD, 1.0, 1, 2)),
        EntityType.SPIDER to listOf(BonusDrop(Material.SPIDER_EYE, 1.0 / 3.0)),
        EntityType.CAVE_SPIDER to listOf(BonusDrop(Material.SPIDER_EYE, 1.0 / 3.0)),
        EntityType.ZOMBIE to ZOMBIE_RARE_DROPS,
        EntityType.HUSK to ZOMBIE_RARE_DROPS,
        EntityType.ZOMBIE_VILLAGER to ZOMBIE_RARE_DROPS,
        EntityType.WITHER_SKELETON to listOf(BonusDrop(Material.WITHER_SKELETON_SKULL, 0.025)),
        EntityType.DROWNED to listOf(BonusDrop(Material.COPPER_INGOT, 0.11)),
        EntityType.PHANTOM to listOf(BonusDrop(Material.PHANTOM_MEMBRANE, 0.5)),
        EntityType.EVOKER to listOf(BonusDrop(Material.EMERALD, 0.5)),
        EntityType.VINDICATOR to listOf(BonusDrop(Material.EMERALD, 0.5)),
        EntityType.ELDER_GUARDIAN to listOf(BonusDrop(Material.WET_SPONGE, 1.0)),
        EntityType.GUARDIAN to listOf(BonusDrop(Material.COD, 0.025)),
        EntityType.RABBIT to listOf(BonusDrop(Material.RABBIT_FOOT, 0.10)),
        EntityType.ZOMBIFIED_PIGLIN to listOf(BonusDrop(Material.GOLD_INGOT, 0.025)),
        EntityType.NAUTILUS to listOf(BonusDrop(Material.NAUTILUS_SHELL, 0.05)),
        EntityType.ZOMBIE_NAUTILUS to listOf(BonusDrop(Material.ROTTEN_FLESH, 1.0, 1, 2)),
        EntityType.STRAY to listOf(BonusDrop(Material.TIPPED_ARROW, 0.5, potion = PotionType.SLOWNESS)),
        EntityType.BOGGED to listOf(BonusDrop(Material.TIPPED_ARROW, 0.5, potion = PotionType.POISON)),
        EntityType.PARCHED to listOf(BonusDrop(Material.TIPPED_ARROW, 0.5, potion = PotionType.WEAKNESS)),
    )

    /** 反射读取失败时的常见生物经验兜底。 */
    private val FALLBACK_XP: Map<EntityType, Int> = mapOf(
        EntityType.CREEPER to 5,
        EntityType.SKELETON to 5,
        EntityType.STRAY to 5,
        EntityType.BOGGED to 5,
        EntityType.WITHER_SKELETON to 5,
        EntityType.SPIDER to 5,
        EntityType.CAVE_SPIDER to 5,
        EntityType.ZOMBIE to 5,
        EntityType.HUSK to 5,
        EntityType.DROWNED to 5,
        EntityType.ZOMBIE_VILLAGER to 5,
        EntityType.ZOMBIFIED_PIGLIN to 5,
        EntityType.PIGLIN to 5,
        EntityType.PIGLIN_BRUTE to 5,
        EntityType.HOGLIN to 5,
        EntityType.ZOGLIN to 5,
        EntityType.BLAZE to 10,
        EntityType.BREEZE to 5,
        EntityType.WITCH to 5,
        EntityType.ENDERMAN to 5,
        EntityType.GHAST to 5,
        EntityType.MAGMA_CUBE to 4,
        EntityType.SLIME to 4,
        EntityType.GUARDIAN to 10,
        EntityType.ELDER_GUARDIAN to 10,
        EntityType.SHULKER to 5,
        EntityType.PHANTOM to 5,
        EntityType.VINDICATOR to 5,
        EntityType.PILLAGER to 5,
        EntityType.EVOKER to 10,
        EntityType.RAVAGER to 20,
        EntityType.WARDEN to 5,
        EntityType.SILVERFISH to 5,
        EntityType.ENDERMITE to 3,
        EntityType.VEX to 3,
        EntityType.COW to 1,
        EntityType.PIG to 1,
        EntityType.SHEEP to 1,
        EntityType.CHICKEN to 1,
        EntityType.RABBIT to 1,
        EntityType.SQUID to 1,
        EntityType.WOLF to 1,
        EntityType.CAT to 1,
        EntityType.VILLAGER to 0,
    )

    /** 以方块中心为球心、足以覆盖方块周围触碰实体的搜索半径（格）。 */
    private const val SEARCH_RADIUS = 1.6

    /** 触碰容差：ExU2 碰撞箱四周内缩 1/32 格，这里用等值外扩来近似。 */
    private const val CONTACT_EPSILON = 1.0 / 32.0

    /** 周期伤害前把原版受伤冷却压到的上限（tick）。 */
    private const val DAMAGE_COOLDOWN_TICKS = 10

    /** 创造锥刺单次结算最多尝试的击杀次数（同 ExU2）。 */
    private const val CREATIVE_HIT_ATTEMPTS = 100
}

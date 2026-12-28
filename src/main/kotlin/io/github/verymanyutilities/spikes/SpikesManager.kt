package io.github.verymanyutilities.spikes

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Bukkit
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
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.potion.PotionType
import org.bukkit.scheduler.BukkitTask
import org.bukkit.util.BoundingBox
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

/**
 * 锥刺管理器：维护已加载的 [SpikesBlock]，按配置的间隔对触碰锥刺的活体造成周期伤害，
 * 并处理各类型的 ExU2 特殊效果（木锥刺不杀生、金锥刺掉经验、钻石锥刺掉玩家击杀限定掉落、
 * 创造锥刺秒杀且无掉落）。
 *
 * - 触碰判定与 ExU2 一致：实体碰撞箱与锥刺方块（含 1/32 容差）相交即触发；
 * - 伤害使用无攻击者的 [DamageType.CACTUS] 伤害来源（受护甲与抗性减免，死亡信息为“被刺死”）；
 *   创造锥刺改用 [DamageType.GENERIC_KILL]（无视护甲 / 抗性 / 无敌，保证秒杀）；
 * - 物理方块为不可见的 [Material.BARRIER]，生存模式下由 [onBlockDamage] 放行破坏（创造锥刺除外）；
 * - 已加载锥刺按 16×16×16 区块段（chunk section）分桶索引：同一区块段内的多个锥刺共享一次
 *   邻近实体查询，锥刺密集时不再对同一区域重复查询。
 */
object SpikesManager : Listener {

    /** 区块段坐标：所在世界 UUID 以及方块坐标右移 4 位得到的段坐标。 */
    private data class SectionKey(val worldId: UUID, val sx: Int, val sy: Int, val sz: Int)

    /**
     * 当前已加载的锥刺方块，按所在区块段（16×16×16）分桶。
     * 周期伤害时以桶为单位查询邻近活体，同一区块段内多个锥刺复用同一份实体列表。
     */
    private val buckets = ConcurrentHashMap<SectionKey, MutableSet<SpikesBlock>>()

    /** 本次伤害即将击杀的实体 -> 造成伤害的锥刺类型；在 [EntityDeathEvent] 中同步消费。 */
    private val pendingKills = HashMap<UUID, SpikeType>()

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        task?.cancel()
        task = null
        buckets.clear()
        pendingKills.clear()
        // 兼容 /reload 或热启用：把已经加载的锥刺方块纳入管理。
        BlockStorage.loadedRebarBlocks.filterIsInstance<SpikesBlock>().forEach(::index)

        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        val interval = SpikesConfig.INTERVAL_TICKS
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
        buckets.clear()
        pendingKills.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 锥刺方块登记 ----

    /** 计算锥刺所在区块段的键（方块坐标右移 4 位即所在 16×16×16 区块段）。 */
    private fun sectionKeyOf(spikes: SpikesBlock): SectionKey {
        val block = spikes.block
        return SectionKey(block.world.uid, block.x shr 4, block.y shr 4, block.z shr 4)
    }

    /**
     * 把锥刺加入其所在区块段的桶。
     * 「取桶 + 加入」放在同一个 [ConcurrentHashMap.compute] 内完成，与 [unindex] 的空桶清理互斥，
     * 避免刚加入的锥刺被并发清理掉桶引用。
     */
    private fun index(spikes: SpikesBlock) {
        val key = sectionKeyOf(spikes)
        buckets.compute(key) { _, existing ->
            (existing ?: ConcurrentHashMap.newKeySet<SpikesBlock>()).also { it.add(spikes) }
        }
    }

    /** 把锥刺从所在区块段的桶移除；若移除后桶为空则一并删除该桶。 */
    private fun unindex(spikes: SpikesBlock) {
        val key = sectionKeyOf(spikes)
        buckets.computeIfPresent(key) { _, set ->
            set.remove(spikes)
            if (set.isEmpty()) null else set
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) index(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) index(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) unindex(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) unindex(block)
    }

    /**
     * 物理方块是屏障（硬度为 -1）；生存模式下客户端仍会发送挖掘开始包并触发 [BlockDamageEvent]。
     * 在这里把可破坏的锥刺标记为瞬间破坏，服务端随后走正常的 BlockBreakEvent / Rebar 掉落流程。
     * 创造锥刺保持不可破坏（与原版 ExU2 一致），仅创造模式玩家可瞬间破坏。
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onBlockDamage(event: BlockDamageEvent) {
        val spikes = BlockStorage.get(event.block) as? SpikesBlock ?: return
        if (!spikes.type.breakableInSurvival) return
        event.instaBreak = true
    }

    // ---- 周期伤害 ----

    /**
     * 按区块段分桶结算周期伤害（主线程执行）：
     * - 每个桶（一个 16×16×16 区块段）只解析一次世界；
     * - 桶内只有 1 个锥刺时，保持原逻辑以该锥刺方块中心、[SEARCH_RADIUS] 为半径查询，避免稀疏场景回归；
     * - 桶内多于 1 个锥刺时，以区块段中心查询一次，半尺寸为 `8 + SEARCH_RADIUS`（恰好覆盖段内任意
     *   锥刺原查询范围），查询到的实体列表复用于桶内全部锥刺；多出的实体由各锥刺的 [touchesSpike] 过滤。
     * 每个锥刺的伤害来源 / 粒子 / 音效仍使用它自己的方块中心，检查与处理顺序与原实现完全一致。
     */
    private fun applySpikeDamage() {
        if (buckets.isEmpty()) return
        val settings = SpikesConfig.settings

        for ((key, bucket) in buckets) {
            if (bucket.isEmpty()) continue
            val world = Bukkit.getWorld(key.worldId) ?: continue

            // 同段多锥刺共享的实体查询结果；单锥刺桶为 null，走下方的原查询。
            val sharedEntities = if (bucket.size > 1) {
                val sectionCenter = Location(
                    world,
                    key.sx * 16 + 8.0,
                    key.sy * 16 + 8.0,
                    key.sz * 16 + 8.0,
                )
                val extent = 8.0 + SEARCH_RADIUS
                world.getNearbyLivingEntities(sectionCenter, extent, extent, extent)
            } else {
                null
            }

            for (spikes in bucket) {
                if (!spikes.isChunkLoaded) continue
                val block = spikes.block
                if (block.type != Material.BARRIER) continue

                val type = spikes.type
                val damage = settings.damage(type)
                if (damage <= 0.0) continue

                val box = BoundingBox(
                    block.x.toDouble(), block.y.toDouble(), block.z.toDouble(),
                    block.x + 1.0, block.y + 1.0, block.z + 1.0,
                )
                val center = Location(world, block.x + 0.5, block.y + 0.5, block.z + 0.5)
                val entities = sharedEntities
                    ?: world.getNearbyLivingEntities(center, SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS)
                var damagedAny = false

                for (entity in entities) {
                    if (!touchesSpike(entity, box, spikes.apex)) continue
                    if (!canBeDamaged(entity)) continue
                    if (hurtEntity(entity, type, damage, center)) damagedAny = true
                }

                if (!damagedAny) continue
                world.spawnParticle(
                    Particle.CRIT,
                    block.x + 0.5, block.y + 0.75, block.z + 0.5,
                    5, 0.22, 0.18, 0.22, 0.05,
                )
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
            // ExU2 木锥刺：生命值已经不高于伤害量时不再受伤；否则按伤害量扣血，永远不会致死。
            if (health <= amount) return false
        }

        // 原版受伤冷却为 20 tick，超过一半（10 tick）后同额伤害就会被原版无敌帧吞掉；
        // 这里把冷却压到 10 tick 以内，保证配置的间隔（默认 10 tick = 0.5 秒）每次都能生效。
        if (entity.noDamageTicks > DAMAGE_COOLDOWN_TICKS) {
            entity.noDamageTicks = DAMAGE_COOLDOWN_TICKS
        }

        val source = DamageSource.builder(damageTypeOf(type))
            .withDamageLocation(center)
            .build()

        // ExU2 金锥刺的 `recentlyHit = 100`：26.3 中经验掉落要求 NMS
        // `lastHurtByPlayerMemoryTime > 0`，锥刺无攻击者，需显式置位，否则永远不掉经验。
        if (type.special == SpikeSpecial.GOLDEN_XP) {
            markRecentlyHitByPlayer(entity)
        }

        val id = entity.uniqueId
        pendingKills[id] = type
        try {
            val before = entity.health
            if (type == SpikeType.CREATIVE) {
                // 与 ExU2 一致：最多尝试 100 次高额伤害，避免被免疫效果或插件拦截时漏杀。
                var hit = false
                for (attempt in 0 until CREATIVE_HIT_ATTEMPTS) {
                    if (entity.isDead || !entity.isValid) break
                    val healthBefore = entity.health
                    entity.damage(amount, source)
                    if (entity.health < healthBefore) hit = true
                }
                return hit
            }

            entity.damage(amount, source)
            return entity.health < before
        } finally {
            pendingKills.remove(id)
        }
    }

    /** 普通锥刺用仙人掌伤害（受护甲 / 抗性减免），创造锥刺用必杀伤害（无视护甲 / 抗性 / 无敌）。 */
    private fun damageTypeOf(type: SpikeType): DamageType =
        if (type == SpikeType.CREATIVE) DamageType.GENERIC_KILL else DamageType.CACTUS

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
            BlockFace.NORTH -> entityBox.maxZ > blockBox.minZ + CONTACT_EPSILON
            BlockFace.SOUTH -> entityBox.minZ < blockBox.maxZ - CONTACT_EPSILON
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

    /**
     * 等价于 ExU2 金锥刺的 `entityIn.recentlyHit = 100`：
     * 26.3 的 `LivingEntity.dropExperience` 要求 `lastHurtByPlayerMemoryTime > 0`，
     * 而锥刺伤害没有攻击者，不置位时 [EntityDeathEvent.droppedExp] 恒为 0。
     * 只写记忆时间、不设置 `lastHurtByPlayer`，因此不会误触发「仅玩家击杀」类战利品。
     */
    private fun markRecentlyHitByPlayer(entity: LivingEntity) {
        if (reflectionFailed) return
        try {
            val getter = handleMethod ?: entity.javaClass.getMethod("getHandle").also { handleMethod = it }
            val handle = getter.invoke(entity) ?: error("NMS handle is null")
            val field = memoryTimeFields.getOrPut(handle.javaClass) { findField(handle.javaClass, "lastHurtByPlayerMemoryTime") }
                ?: error("NMS LivingEntity.lastHurtByPlayerMemoryTime not found")
            field.setInt(handle, PLAYER_HURT_MEMORY_TICKS)
        } catch (e: ReflectiveOperationException) {
            reflectionFailed = true
            VeryManyUtilitiesAddon.instance.logger.warning("无法设置锥刺经验掉落标记: ${e.message}")
        } catch (e: IllegalStateException) {
            reflectionFailed = true
            VeryManyUtilitiesAddon.instance.logger.warning("无法设置锥刺经验掉落标记: ${e.message}")
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private var handleMethod: Method? = null
    private val memoryTimeFields = ConcurrentHashMap<Class<*>, Field?>()
    private var reflectionFailed = false

    // ---- 击杀特判（金锥刺经验 / 钻石锥刺掉落 / 创造锥刺无掉落）----

    @EventHandler(priority = EventPriority.NORMAL)
    fun onEntityDeath(event: EntityDeathEvent) {
        val type = pendingKills.remove(event.entity.uniqueId) ?: return
        when (type.special) {
            // ExU2：普通锥刺（石 / 铁）杀死生物时清空经验，但保留普通掉落。
            SpikeSpecial.NONE -> event.droppedExp = 0

            // ExU2：木锥刺不会杀死生物，这里无需处理。
            SpikeSpecial.WOODEN -> {}

            // ExU2：金锥刺不清空经验，被它杀死的生物照常掉落经验。
            SpikeSpecial.GOLDEN_XP -> {}

            // ExU2：钻石锥刺补发「仅玩家击杀」限定掉落，且不掉经验。
            SpikeSpecial.DIAMOND_LOOT -> {
                addPlayerOnlyDrops(event.entity, event)
                event.droppedExp = 0
            }

            // ExU2：创造锥刺秒杀且没有任何掉落（连爆炸粒子都会清空掉落物）。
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
        }
    }

    /**
     * 钻石锥刺：补发原版战利品表中带 `killed_by_player` 条件的掉落（普通击杀不会掉落的部分）。
     * ExU2 用假玩家补刀来满足该条件，这里改为按原版概率直接补发；
     * 覆盖当前版本原版生物的主要玩家击杀限定掉落，未列出的生物只保留普通掉落。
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

    /** 以方块中心为球心、足以覆盖方块周围触碰实体的搜索半径（格）。 */
    private const val SEARCH_RADIUS = 1.6

    /** 触碰容差：ExU2 碰撞箱四周内缩 1/32 格，这里用等值外扩来近似。 */
    private const val CONTACT_EPSILON = 1.0 / 32.0

    /** 周期伤害前把原版受伤冷却压到的上限（tick）。 */
    private const val DAMAGE_COOLDOWN_TICKS = 10

    /** 创造锥刺单次结算最多尝试的击杀次数（同 ExU2）。 */
    private const val CREATIVE_HIT_ATTEMPTS = 100

    /** 金锥刺经验掉落标记的持续 tick（同 ExU2 `recentlyHit = 100` / Paper `setKiller`）。 */
    private const val PLAYER_HURT_MEMORY_TICKS = 100
}

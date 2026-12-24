package io.github.verymanyutilites.unstable

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Container
import org.bukkit.entity.EntityType
import org.bukkit.entity.IronGolem
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.world.LootGenerateEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * 分割徽章的获取与激活仪式（ExU 复古）。
 *
 * - 获取：地牢 / 要塞 / 试炼密室宝箱战利品注入，或凋灵稀有掉落，均为未激活状态；
 * - 激活：午夜在符合结构的泥土祭坛（附魔台 + 8 红石粉 + 外圈泥土 + 低亮度）上宰杀生物，
 *   落雷、土地转为诅咒之土，并激活背包内全部未激活徽章（256 次使用）；
 * - 伪逆：仅末地类型维度。信标 + 9×9 螺旋（40 红石粉 + 40 绊线）+ 四方位箱子（距信标 5 格）
 *   结构校验与四箱祭品校验通过后，Shift+右键信标显示进度 / `Everything is prepared.`；
 *   在仪式区域内献祭铁傀儡开阵（祭品与信标 / 箱子一并摧毁），击杀 100 只加速怪物后将背包内
 *   第一枚已激活徽章转化为伪逆徽章（无限耐久）。死亡或离开末地则仪式失败并清理怪物。
 */
object SigilRitualManager : Listener {

    private const val RITUAL_RADIUS = 5
    private const val TOTAL_OFFERINGS = 12
    private const val MAX_ALIVE_MOBS = 24
    private const val RITUAL_CENTER = 0.5

    private class RitualState(
        val owner: UUID,
        val world: World,
        val center: Location,
        val alive: MutableSet<UUID> = HashSet(),
        var spawned: Int = 0,
        var killed: Int = 0,
        var missingSigilWarned: Boolean = false,
    )

    private data class RitualStatus(
        val inEnd: Boolean,
        val formed: Boolean,
        val redstone: Int,
        val string: Int,
        val chests: Int,
        val north: Int,
        val east: Int,
        val south: Int,
        val west: Int,
    ) {
        val prepared: Boolean
            get() = inEnd && formed && chests == 4 &&
                north == TOTAL_OFFERINGS && east == TOTAL_OFFERINGS &&
                south == TOTAL_OFFERINGS && west == TOTAL_OFFERINGS
    }

    private val pseudoRituals = HashMap<UUID, RitualState>()
    private var task: BukkitTask? = null

    private val northItems = setOf(
        Material.STONE, Material.GLASS, Material.CHARCOAL, Material.GOLD_INGOT,
        Material.IRON_INGOT, Material.COOKED_PORKCHOP, Material.COOKED_BEEF,
        Material.TERRACOTTA, Material.COOKED_CHICKEN, Material.GREEN_DYE,
        Material.BAKED_POTATO, Material.COOKED_COD,
    )
    private val southItems = setOf(
        Material.DIRT, Material.GRASS_BLOCK, Material.SAND, Material.GRAVEL, Material.CLAY,
        Material.COAL_ORE, Material.IRON_ORE, Material.GOLD_ORE, Material.REDSTONE_ORE,
        Material.DIAMOND_ORE, Material.EMERALD_ORE, Material.LAPIS_ORE,
    )

    private val altarRedstoneOffsets = listOf(
        -1 to -1, 0 to -1, 1 to -1,
        -1 to 0, 1 to 0,
        -1 to 1, 0 to 1, 1 to 1,
    )

    private val ritualMobTypes = listOf(
        EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.CREEPER,
        EntityType.HUSK, EntityType.STRAY, EntityType.WITCH, EntityType.ZOMBIFIED_PIGLIN,
        EntityType.ENDERMAN, EntityType.PILLAGER,
    )

    private fun isEndWorld(world: World): Boolean = world.environment == World.Environment.THE_END

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        pseudoRituals.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tickPseudoRituals() }, 20L, 10L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        pseudoRituals.clear()
        for (world in Bukkit.getWorlds()) {
            for (entity in world.entities) {
                if (entity.persistentDataContainer.has(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE)) {
                    entity.remove()
                }
            }
        }
        HandlerList.unregisterAll(this)
    }

    // ---- 获取 ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onLootGenerate(event: LootGenerateEvent) {
        val tableKey = event.lootTable?.key?.key ?: return
        if (!tableKey.contains("dungeon") && !tableKey.contains("stronghold") &&
            !tableKey.contains("trial_chambers")
        ) return
        if (Random.nextDouble() >= UnstableConfig.settings.dungeonSigilChance) return
        event.loot.add(DivisionSigilItem.stack(DivisionSigilItem.STATE_INACTIVE))
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onEntityDeath(event: EntityDeathEvent) {
        val entity = event.entity
        if (entity.type == EntityType.WITHER &&
            Random.nextDouble() < UnstableConfig.settings.witherSigilChance
        ) {
            event.drops.add(DivisionSigilItem.stack(DivisionSigilItem.STATE_INACTIVE))
        }
        if (entity is IronGolem) {
            tryStartPseudoRitual(entity)
        }
        // 午夜祭坛献祭：由玩家宰杀的生物 / 怪物（不含玩家自身）。
        if (entity is Player) return
        val killer = event.damageSource.causingEntity as? Player ?: return
        tryActivateAltar(entity.location, killer)
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onPlayerDeath(event: PlayerDeathEvent) {
        val ritual = pseudoRituals.remove(event.entity.uniqueId) ?: return
        clearRitualMobs(ritual)
        event.entity.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_failed"))
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerChangedWorld(event: PlayerChangedWorldEvent) {
        val player = event.player
        val ritual = pseudoRituals[player.uniqueId] ?: return
        if (player.world != ritual.world || !isEndWorld(player.world)) {
            pseudoRituals.remove(player.uniqueId)
            clearRitualMobs(ritual)
            player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_left_end"))
        }
    }

    // ---- 激活仪式 ----

    private fun tryActivateAltar(location: Location, player: Player) {
        val settings = UnstableConfig.settings
        val world = location.world
        if (!DivisionSigilItem.isMidnight(world.time, settings.midnightWindow)) return
        val altar = findAltar(location.block) ?: return

        val activated = updateSigils(player) { stack ->
            if (DivisionSigilItem.stateOf(stack) == DivisionSigilItem.STATE_INACTIVE) {
                DivisionSigilItem.applyState(stack.clone(), DivisionSigilItem.STATE_ACTIVE, settings.sigilUses)
            } else null
        }
        if (activated <= 0) return

        world.strikeLightning(altar.location.toCenterLocation())
        spreadCursedEarth(world, altar, activated, settings.curseChancePerSigil * activated)
        player.sendMessage(Component.translatable("verymanyutilites.message.sigil.activated"))
    }

    /** 祭坛结构：附魔台在泥土/草上、周围 8 个红石粉、外圈泥土、露天、低亮度。 */
    private fun findAltar(origin: Block): Block? {
        val settings = UnstableConfig.settings
        for (dx in -2..2) {
            for (dy in -2..2) {
                for (dz in -2..2) {
                    val block = origin.getRelative(dx, dy, dz)
                    if (block.type == Material.ENCHANTING_TABLE && isValidAltar(block, settings.ritualLightThreshold)) {
                        return block
                    }
                }
            }
        }
        return null
    }

    private fun isValidAltar(altar: Block, lightThreshold: Int): Boolean {
        if (!isDirt(altar.getRelative(BlockFace.DOWN).type)) return false

        for ((dx, dz) in altarRedstoneOffsets) {
            val redstone = altar.getRelative(dx, 0, dz)
            if (redstone.type != Material.REDSTONE_WIRE) return false
            if (!isDirt(redstone.getRelative(BlockFace.DOWN).type)) return false
        }

        // 外侧至少再多一圈泥土 / 草地。
        for (dx in -2..2) {
            for (dz in -2..2) {
                if (abs(dx) <= 1 && abs(dz) <= 1) continue
                if (!isDirt(altar.getRelative(dx, 0, dz).type)) return false
            }
        }

        // 附魔台必须露天，且周围亮度不能过高。
        val above = altar.getRelative(BlockFace.UP)
        if (above.getLightLevel().toInt() > lightThreshold) return false
        for (y in altar.y + 1 until altar.world.maxHeight) {
            val b = altar.world.getBlockAt(altar.x, y, altar.z)
            if (b.type.isSolid) return false
        }
        return true
    }

    private fun isDirt(material: Material): Boolean =
        material == Material.DIRT || material == Material.GRASS_BLOCK || material == Material.MYCELIUM ||
            material == Material.PODZOL || material == Material.COARSE_DIRT || material == Material.ROOTED_DIRT

    private fun spreadCursedEarth(world: World, altar: Block, sigilCount: Int, baseChance: Double) {
        val chance = (baseChance * sigilCount.coerceAtMost(8)).coerceIn(0.0, 1.0)
        for (dx in -5..5) {
            for (dy in -2..2) {
                for (dz in -5..5) {
                    if (Random.nextDouble() >= chance) continue
                    val target = altar.getRelative(dx, dy, dz)
                    if (!isDirt(target.type)) continue
                    if (Bukkit.getPluginManager().isPluginEnabled("Rebar")) {
                        val placed = runCatching {
                            io.github.pylonmc.rebar.block.BlockStorage.placeBlock(target, VmuKeys.CURSED_EARTH)
                        }.getOrNull()
                        if (placed != null) continue
                    }
                    target.type = Material.DIRT
                }
            }
        }
    }

    // ---- 伪逆仪式：Rebar 多方块登记与校验 ----

    /**
     * 将末地里的原版信标登记为 [RitualBeaconBlock] 多方块核心（已是则直接返回）。
     * 物理方块不变，仍保留原版信标功能；登记后结构成形由 Rebar 多方块系统跟踪。
     */
    private fun ensureRitualBeacon(block: Block, player: Player? = null): RitualBeaconBlock? {
        val existing = BlockStorage.get(block)
        if (existing is RitualBeaconBlock) return existing
        if (existing != null) return null
        if (block.type != Material.BEACON || !isEndWorld(block.world)) return null
        val placed = BlockStorage.placeBlock(
            block,
            VmuKeys.RITUAL_BEACON,
            BlockCreateContext.Default(player = player, block = block, shouldSetType = false),
        )
        return placed as? RitualBeaconBlock
    }

    private fun chestInventory(beacon: RitualBeaconBlock, label: String): Inventory? {
        val block = beacon.getMultiblockBlock(label) ?: return null
        if (block.type != Material.CHEST) return null
        return (block.state as? Container)?.inventory
    }

    private fun inspectRitual(beacon: RitualBeaconBlock): RitualStatus {
        val block = beacon.block
        if (!isEndWorld(block.world)) return RitualStatus(false, false, 0, 0, 0, 0, 0, 0, 0)
        val redstone = RitualBeaconBlock.REDSTONE_OFFSETS.count { (dx, dz) ->
            block.getRelative(dx, 0, dz).type == Material.REDSTONE_WIRE
        }
        val string = RitualBeaconBlock.STRING_OFFSETS.count { (dx, dz) ->
            block.getRelative(dx, 0, dz).type == Material.TRIPWIRE
        }
        val chests = RitualBeaconBlock.CHEST_LABELS.map { chestInventory(beacon, it) }
        return RitualStatus(
            inEnd = true,
            // 结构是否成形以 Rebar 多方块系统为准（含跨区块加载与幽灵方块状态）。
            formed = beacon.isFormedAndFullyLoaded(),
            redstone = redstone,
            string = string,
            chests = chests.count { it != null },
            north = chests[0]?.let(::countNorth) ?: 0,
            east = chests[1]?.let(::countEast) ?: 0,
            south = chests[2]?.let(::countSouth) ?: 0,
            west = chests[3]?.let(::countWest) ?: 0,
        )
    }

    private fun countNorth(inv: Inventory): Int =
        inv.contents.filterNotNull().map { it.type }.toSet().count { it in northItems }

    private fun countSouth(inv: Inventory): Int =
        inv.contents.filterNotNull().map { it.type }.toSet().count { it in southItems }

    /** 12 种效果不同的药水：按实际药水效果类型去重。 */
    private fun countEast(inv: Inventory): Int {
        val effects = HashSet<String>()
        for (stack in inv.contents) {
            if (stack == null || stack.type !in potionTypes) continue
            val data = stack.getData(DataComponentTypes.POTION_CONTENTS) ?: continue
            for (effect in data.allEffects()) {
                effects.add(effect.type.key.toString())
            }
        }
        return effects.size.coerceAtMost(TOTAL_OFFERINGS)
    }

    /** 12 张不同的音乐唱片。 */
    private fun countWest(inv: Inventory): Int =
        inv.contents.filterNotNull().map { it.type }.filter { it.name.startsWith("MUSIC_DISC_") }
            .toSet().size.coerceAtMost(TOTAL_OFFERINGS)

    private val potionTypes = setOf(Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION)

    private fun progressMessage(status: RitualStatus): Component = Component.translatable(
        "verymanyutilites.message.sigil.pseudo_progress",
        RebarArgument.of("redstone", status.redstone),
        RebarArgument.of("string", status.string),
        RebarArgument.of("chests", status.chests),
        RebarArgument.of("north", status.north),
        RebarArgument.of("east", status.east),
        RebarArgument.of("south", status.south),
        RebarArgument.of("west", status.west),
    )

    // ---- 伪逆仪式：进度查询 ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onShiftRightClickBeacon(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick || !event.player.isSneaking) return
        val player = event.player
        if (DivisionSigilItem.stateOf(player.inventory.itemInMainHand) != DivisionSigilItem.STATE_ACTIVE) return
        val clicked = event.clickedBlock ?: return
        if (clicked.type != Material.BEACON || !isEndWorld(clicked.world)) return

        // 首次交互时把原版信标登记为 Rebar 多方块核心，之后结构校验 / 幽灵方块由 Rebar 跟踪。
        val beacon = ensureRitualBeacon(clicked, player) ?: return
        val status = inspectRitual(beacon)
        if (status.prepared) {
            player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_ready"))
        } else {
            player.sendMessage(progressMessage(status))
        }
        // 阻止原版信标界面弹出，保证进度消息可见。
        event.isCancelled = true
    }

    // ---- 伪逆仪式：开始 / 进行 / 结束 ----

    private fun tryStartPseudoRitual(golem: IronGolem) {
        val player = golem.killer ?: return
        if (pseudoRituals.containsKey(player.uniqueId)) return
        if (!isEndWorld(golem.world) || !isEndWorld(player.world)) return

        val beacon = findPreparedBeacon(golem.location, player) ?: return
        if (findFirstActiveSigilSlot(player) == null) {
            player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_need_sigil"))
            return
        }
        startRitual(player, beacon)
    }

    /** 在铁傀儡附近的仪式区域内寻找已完全准备好的 Rebar 多方块信标。 */
    private fun findPreparedBeacon(origin: Location, player: Player?): RitualBeaconBlock? {
        val world = origin.world
        val baseX = origin.blockX
        val baseY = origin.blockY
        val baseZ = origin.blockZ
        for (dy in -4..4) {
            for (dx in -RITUAL_RADIUS..RITUAL_RADIUS) {
                for (dz in -RITUAL_RADIUS..RITUAL_RADIUS) {
                    val block = world.getBlockAt(baseX + dx, baseY + dy, baseZ + dz)
                    if (block.type != Material.BEACON) continue
                    // 未登记的普通信标仅在看起来像仪式结构时才登记，避免误转换无关信标。
                    val wrapped = BlockStorage.get(block) is RitualBeaconBlock
                    if (!wrapped && !looksLikeRitual(block)) continue
                    val beacon = ensureRitualBeacon(block, player) ?: continue
                    if (inspectRitual(beacon).prepared) return beacon
                }
            }
        }
        return null
    }

    private fun looksLikeRitual(block: Block): Boolean {
        val hasRedstone = RitualBeaconBlock.REDSTONE_OFFSETS.any { (dx, dz) ->
            block.getRelative(dx, 0, dz).type == Material.REDSTONE_WIRE
        }
        if (!hasRedstone) return false
        return RitualBeaconBlock.CHEST_OFFSETS.any { (dx, dz) ->
            block.getRelative(dx, 0, dz).type == Material.CHEST
        }
    }

    private fun startRitual(player: Player, beacon: RitualBeaconBlock) {
        val block = beacon.block
        val world = block.world
        val center = Location(world, block.x + RITUAL_CENTER, block.y + 0.5, block.z + RITUAL_CENTER)

        // 祭品化为乌有：清空四箱并连同信标一起摧毁。
        for (label in RitualBeaconBlock.CHEST_LABELS) {
            val chestBlock = beacon.getMultiblockBlock(label) ?: continue
            if (chestBlock.type == Material.CHEST) {
                (chestBlock.state as? Container)?.inventory?.clear()
                chestBlock.setBlockData(Material.AIR.createBlockData(), false)
            }
        }
        // 通过 Rebar 移除多方块核心（清理幽灵方块与多方块缓存），不掉落信标。
        BlockStorage.breakBlock(block, BlockBreakContext.PluginBreak(block, normallyDrops = false))
        world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 6, 1.0, 0.4, 1.0, 0.1)
        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 2.0f, 0.8f)

        val ritual = RitualState(player.uniqueId, world, center)
        pseudoRituals[player.uniqueId] = ritual
        player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_started"))
        spawnRitualMobs(ritual)
    }

    private fun spawnRitualMobs(ritual: RitualState) {
        val total = UnstableConfig.settings.pseudoKillRequired
        val player = Bukkit.getPlayer(ritual.owner) ?: return
        while (ritual.spawned < total && ritual.alive.size < MAX_ALIVE_MOBS) {
            val location = findSpawnLocation(ritual) ?: return
            val entity = ritual.world.spawnEntity(location, ritualMobTypes.random()) as? Mob ?: return
            entity.addPotionEffect(PotionEffect(PotionEffectType.SPEED, Int.MAX_VALUE, 1))
            entity.persistentDataContainer.set(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE, 1)
            entity.persistentDataContainer.set(
                VmuKeys.PSEUDO_RITUAL_OWNER,
                PersistentDataType.STRING,
                ritual.owner.toString(),
            )
            entity.target = player
            ritual.alive.add(entity.uniqueId)
            ritual.spawned++
        }
    }

    private fun findSpawnLocation(ritual: RitualState): Location? {
        val world = ritual.world
        val cx = ritual.center.x
        val cy = ritual.center.blockY
        val cz = ritual.center.z
        repeat(16) {
            val angle = Random.nextDouble() * Math.PI * 2
            val radius = 4.0 + Random.nextDouble() * 7.0
            val x = floor(cx + cos(angle) * radius).toInt()
            val z = floor(cz + sin(angle) * radius).toInt()
            for (dy in 3 downTo -2) {
                val y = cy + dy
                val feet = world.getBlockAt(x, y, z)
                val head = world.getBlockAt(x, y + 1, z)
                val below = world.getBlockAt(x, y - 1, z)
                if (below.type.isSolid && feet.isPassable && head.isPassable) {
                    return Location(world, x + 0.5, y.toDouble(), z + 0.5)
                }
            }
        }
        return null
    }

    private fun tickPseudoRituals() {
        if (pseudoRituals.isEmpty()) return
        val total = UnstableConfig.settings.pseudoKillRequired
        val iterator = pseudoRituals.values.iterator()
        while (iterator.hasNext()) {
            val ritual = iterator.next()
            val player = Bukkit.getPlayer(ritual.owner)
            if (player == null || !player.isOnline) {
                iterator.remove()
                clearRitualMobs(ritual)
                continue
            }
            // 离开末地类型维度 / 死亡即失败。
            if (player.isDead || player.world != ritual.world || !isEndWorld(player.world)) {
                iterator.remove()
                clearRitualMobs(ritual)
                player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_left_end"))
                continue
            }

            // 校准存活怪物：非死亡消失的补回名额，并持续把仇恨拉回仪式主人。
            val aliveIterator = ritual.alive.iterator()
            while (aliveIterator.hasNext()) {
                val id = aliveIterator.next()
                val entity = Bukkit.getEntity(id)
                if (entity == null || !entity.isValid) {
                    aliveIterator.remove()
                    ritual.spawned = (ritual.spawned - 1).coerceAtLeast(0)
                } else if (entity is Mob && entity.target != player) {
                    entity.target = player
                }
            }

            if (ritual.killed >= total) {
                val slot = findFirstActiveSigilSlot(player)
                if (slot == null) {
                    if (!ritual.missingSigilWarned) {
                        ritual.missingSigilWarned = true
                        player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_need_sigil"))
                    }
                    continue
                }
                val stack = player.inventory.getItem(slot) ?: continue
                player.inventory.setItem(
                    slot,
                    DivisionSigilItem.applyState(stack.clone(), DivisionSigilItem.STATE_PSEUDO, Int.MAX_VALUE),
                )
                player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_done"))
                iterator.remove()
                clearRitualMobs(ritual)
                continue
            }
            spawnRitualMobs(ritual)
        }
    }

    /** 统计仪式怪物击杀（任何死亡方式均计数，避免环境击杀导致仪式卡死）。 */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onRitualMobDeath(event: EntityDeathEvent) {
        val entity = event.entity
        if (!entity.persistentDataContainer.has(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE)) return
        val owner = entity.persistentDataContainer.get(VmuKeys.PSEUDO_RITUAL_OWNER, PersistentDataType.STRING)
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return
        val ritual = pseudoRituals[owner] ?: return
        if (ritual.alive.remove(entity.uniqueId)) {
            ritual.killed++
        }
    }

    /** 清理某个仪式的全部怪物（按 owner 标记隔离，多仪式互不影响）。 */
    private fun clearRitualMobs(ritual: RitualState) {
        val owner = ritual.owner.toString()
        for (world in Bukkit.getWorlds()) {
            for (entity in world.entities) {
                if (entity.persistentDataContainer.get(VmuKeys.PSEUDO_RITUAL_OWNER, PersistentDataType.STRING) == owner) {
                    entity.remove()
                }
            }
        }
        ritual.alive.clear()
    }

    private fun findFirstActiveSigilSlot(player: Player): Int? {
        val inv = player.inventory
        for (slot in 0 until inv.size) {
            val stack = inv.getItem(slot) ?: continue
            if (DivisionSigilItem.isSigil(stack) && DivisionSigilItem.stateOf(stack) == DivisionSigilItem.STATE_ACTIVE) {
                return slot
            }
        }
        return null
    }

    /** 遍历玩家背包更新徽章状态；返回实际更新的个数。 */
    private fun updateSigils(player: Player, transform: (ItemStack) -> ItemStack?): Int {
        var count = 0
        val inv = player.inventory
        for (slot in 0 until inv.size) {
            val stack = inv.getItem(slot) ?: continue
            if (!DivisionSigilItem.isSigil(stack)) continue
            val updated = transform(stack) ?: continue
            inv.setItem(slot, updated)
            count++
        }
        return count
    }
}

package io.github.verymanyutilites.unstable

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.JoinConfiguration
import org.bukkit.Bukkit
import org.bukkit.Difficulty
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

    private data class ChestReport(
        val present: Boolean,
        val count: Int,
        val required: Int = TOTAL_OFFERINGS,
        val missingItems: List<Material> = emptyList(),
        val missingPotions: Int = 0,
        val currentEffects: List<Component> = emptyList(),
        val missingDiscs: Int = 0,
        val missingClassicDiscs: List<Material> = emptyList(),
    ) {
        val ok: Boolean get() = present && count >= required
    }

    private data class RitualStatus(
        val inEnd: Boolean,
        val difficultyOk: Boolean,
        val formed: Boolean,
        val redstone: Int,
        val string: Int,
        val chests: Int,
        val north: ChestReport,
        val east: ChestReport,
        val south: ChestReport,
        val west: ChestReport,
    ) {
        val prepared: Boolean
            get() = inEnd && difficultyOk && formed &&
                north.ok && east.ok && south.ok && west.ok
    }

    private data class AltarStatus(
        val timeOk: Boolean,
        val redstoneOk: Boolean,
        val redstoneCount: Int,
        val grassOk: Boolean,
        val grassMissing: Int,
        val darknessOk: Boolean,
        val lightLevel: Int,
        val moonOk: Boolean,
        val blocker: Block?,
    ) {
        val structureOk: Boolean
            get() = redstoneOk && grassOk && darknessOk && moonOk
        val valid: Boolean
            get() = timeOk && structureOk
    }

    private val pseudoRituals = HashMap<UUID, RitualState>()
    private var task: BukkitTask? = null

    private val northItems = listOf(
        Material.STONE, Material.GLASS, Material.CHARCOAL, Material.GOLD_INGOT,
        Material.IRON_INGOT, Material.COOKED_PORKCHOP, Material.COOKED_BEEF,
        Material.TERRACOTTA, Material.COOKED_CHICKEN, Material.GREEN_DYE,
        Material.BAKED_POTATO, Material.COOKED_COD,
    )
    private val southItems = listOf(
        Material.DIRT, Material.GRASS_BLOCK, Material.SAND, Material.GRAVEL, Material.CLAY,
        Material.COAL_ORE, Material.IRON_ORE, Material.GOLD_ORE, Material.REDSTONE_ORE,
        Material.DIAMOND_ORE, Material.EMERALD_ORE, Material.LAPIS_ORE,
    )
    private val classicDiscs = listOf(
        Material.MUSIC_DISC_13, Material.MUSIC_DISC_CAT, Material.MUSIC_DISC_BLOCKS,
        Material.MUSIC_DISC_CHIRP, Material.MUSIC_DISC_FAR, Material.MUSIC_DISC_MALL,
        Material.MUSIC_DISC_MELLOHI, Material.MUSIC_DISC_STAL, Material.MUSIC_DISC_STRAD,
        Material.MUSIC_DISC_WARD, Material.MUSIC_DISC_11, Material.MUSIC_DISC_WAIT,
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
        spreadCursedEarth(world, altar, activated, settings.curseChancePerSigil)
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
        val status = inspectAltar(altar, lightThreshold)
        return status.redstoneOk && status.grassOk && status.darknessOk && status.moonOk
    }

    /** 统计激活祭坛的各项条件，供祭坛校验与 Shift+右键附魔台的逐项提示共用。 */
    private fun inspectAltar(altar: Block, lightThreshold: Int): AltarStatus {
        val timeOk = DivisionSigilItem.isMidnight(altar.world.time, UnstableConfig.settings.midnightWindow)
        val redstoneCount = altarRedstoneOffsets.count { (dx, dz) ->
            altar.getRelative(dx, 0, dz).type == Material.REDSTONE_WIRE
        }
        val redstoneBelowMissing = altarRedstoneOffsets.count { (dx, dz) ->
            !isDirt(altar.getRelative(dx, 0, dz).getRelative(BlockFace.DOWN).type)
        }
        val baseOk = isDirt(altar.getRelative(BlockFace.DOWN).type)
        var outerMissing = 0
        for (dx in -2..2) {
            for (dz in -2..2) {
                if (abs(dx) <= 1 && abs(dz) <= 1) continue
                if (!isDirt(altar.getRelative(dx, 0, dz).type)) outerMissing++
            }
        }
        val grassOk = baseOk && redstoneBelowMissing == 0 && outerMissing == 0
        val grassMissing = (if (baseOk) 0 else 1) + redstoneBelowMissing + outerMissing
        val lightLevel = altar.getRelative(BlockFace.UP).getLightLevel().toInt()
        val darknessOk = lightLevel <= lightThreshold
        var blocker: Block? = null
        for (y in altar.y + 1 until altar.world.maxHeight) {
            val above = altar.world.getBlockAt(altar.x, y, altar.z)
            if (above.type.isSolid) {
                blocker = above
                break
            }
        }
        return AltarStatus(
            timeOk = timeOk,
            redstoneOk = redstoneCount == altarRedstoneOffsets.size,
            redstoneCount = redstoneCount,
            grassOk = grassOk,
            grassMissing = grassMissing,
            darknessOk = darknessOk,
            lightLevel = lightLevel,
            moonOk = blocker == null,
            blocker = blocker,
        )
    }

    private fun isDirt(material: Material): Boolean =
        material == Material.DIRT || material == Material.GRASS_BLOCK || material == Material.MYCELIUM ||
            material == Material.PODZOL || material == Material.COARSE_DIRT || material == Material.ROOTED_DIRT

    /** 按激活的徽章数（最多计 8 枚）叠加每枚徽章的诅咒之土转化概率。 */
    private fun spreadCursedEarth(world: World, altar: Block, sigilCount: Int, chancePerSigil: Double) {
        val chance = (chancePerSigil * sigilCount.coerceAtMost(8)).coerceIn(0.0, 1.0)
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

    private fun inspectRitual(center: Block, beacon: RitualBeaconBlock?): RitualStatus {
        val world = center.world
        val redstone = RitualBeaconBlock.REDSTONE_OFFSETS.count { (dx, dz) ->
            center.getRelative(dx, 0, dz).type == Material.REDSTONE_WIRE
        }
        val string = RitualBeaconBlock.STRING_OFFSETS.count { (dx, dz) ->
            center.getRelative(dx, 0, dz).type == Material.TRIPWIRE
        }
        val chestBlocks = RitualBeaconBlock.CHEST_LABELS.mapIndexed { index, label ->
            val (dx, dz) = RitualBeaconBlock.CHEST_OFFSETS[index]
            val block = beacon?.getMultiblockBlock(label) ?: center.getRelative(dx, 0, dz)
            block.takeIf { it.type == Material.CHEST }
        }
        val chests = chestBlocks.count { it != null }
        val inventories = chestBlocks.map { block -> block?.let { (it.state as? Container)?.inventory } }
        val rawFormed = redstone == RitualBeaconBlock.REDSTONE_OFFSETS.size &&
            string == RitualBeaconBlock.STRING_OFFSETS.size &&
            chests == RitualBeaconBlock.CHEST_LABELS.size
        return RitualStatus(
            inEnd = isEndWorld(world),
            difficultyOk = world.difficulty != Difficulty.PEACEFUL,
            // 已登记时以 Rebar 多方块系统为准（含跨区块加载与幽灵方块状态）。
            formed = if (beacon != null) beacon.isFormedAndFullyLoaded() else rawFormed,
            redstone = redstone,
            string = string,
            chests = chests,
            north = northReport(chestBlocks[0] != null, inventories[0]),
            east = eastReport(chestBlocks[1] != null, inventories[1]),
            south = southReport(chestBlocks[2] != null, inventories[2]),
            west = westReport(chestBlocks[3] != null, inventories[3]),
        )
    }

    private fun northReport(present: Boolean, inv: Inventory?): ChestReport {
        if (!present) return ChestReport(false, 0)
        if (inv == null) return ChestReport(true, 0, missingItems = northItems)
        val types = inv.contents.filterNotNull().map { it.type }.toSet()
        return ChestReport(
            present = true,
            count = types.count { it in northItems },
            missingItems = northItems.filter { it !in types },
        )
    }

    private fun southReport(present: Boolean, inv: Inventory?): ChestReport {
        if (!present) return ChestReport(false, 0)
        if (inv == null) return ChestReport(true, 0, missingItems = southItems)
        val types = inv.contents.filterNotNull().map { it.type }.toSet()
        return ChestReport(
            present = true,
            count = types.count { it in southItems },
            missingItems = southItems.filter { it !in types },
        )
    }

    /** 12 种效果不同的药水：按实际药水效果类型去重，并列出已计入的效果。 */
    private fun eastReport(present: Boolean, inv: Inventory?): ChestReport {
        if (!present) return ChestReport(false, 0)
        val effects = LinkedHashMap<String, PotionEffectType>()
        if (inv != null) {
            for (stack in inv.contents) {
                if (stack == null || stack.type !in potionTypes) continue
                val data = stack.getData(DataComponentTypes.POTION_CONTENTS) ?: continue
                for (effect in data.allEffects()) {
                    effects.putIfAbsent(effect.type.key.toString(), effect.type)
                }
            }
        }
        return ChestReport(
            present = true,
            count = effects.size.coerceAtMost(TOTAL_OFFERINGS),
            missingPotions = (TOTAL_OFFERINGS - effects.size).coerceAtLeast(0),
            currentEffects = effects.values.take(TOTAL_OFFERINGS)
                .map { Component.translatable(it.translationKey()) },
        )
    }

    /** 12 张不同的音乐唱片；同时列出经典 12 张中尚未放入的唱片作为提示。 */
    private fun westReport(present: Boolean, inv: Inventory?): ChestReport {
        if (!present) return ChestReport(false, 0)
        val types = inv?.contents?.filterNotNull()?.map { it.type }
            ?.filter { it.name.startsWith("MUSIC_DISC_") }?.toSet() ?: emptySet()
        return ChestReport(
            present = true,
            count = types.size.coerceAtMost(TOTAL_OFFERINGS),
            missingDiscs = (TOTAL_OFFERINGS - types.size).coerceAtLeast(0),
            missingClassicDiscs = classicDiscs.filter { it !in types },
        )
    }

    private val potionTypes = setOf(Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION)

    // ---- 条件提示：文案与格式化 ----

    private fun flag(ok: Boolean): String = if (ok) "✓" else "✗"

    private fun joinNames(parts: List<Component>): Component =
        if (parts.isEmpty()) Component.empty()
        else Component.join(JoinConfiguration.separator(Component.text("、")), parts)

    private fun materialName(material: Material): Component =
        Component.translatable(material.translationKey())

    private fun arg(name: String, value: String): RebarArgument = RebarArgument.of(name, value)
    private fun arg(name: String, value: Int): RebarArgument = RebarArgument.of(name, value)
    private fun arg(name: String, value: Component): RebarArgument = RebarArgument.of(name, value)

    private fun t(key: String, vararg args: RebarArgument): Component =
        Component.translatable("verymanyutilites.message.sigil.$key", *args)

    /** 将世界时间转为 HH:MM（0 tick = 06:00，18000 tick = 00:00）。 */
    private fun formatWorldTime(ticks: Long): String {
        val time = Math.floorMod(ticks, 24000L)
        val hours = ((time / 1000L) + 6L) % 24L
        val minutes = ((time % 1000L) * 60L) / 1000L
        return "%02d:%02d".format(hours, minutes)
    }

    private fun midnightWindowText(): String {
        val window = UnstableConfig.settings.midnightWindow.toLong()
        return "${formatWorldTime(18000L - window)}–${formatWorldTime(18000L + window)}"
    }

    // ---- 激活仪式：Shift+右键附魔台逐项提示 ----

    private fun sendAltarStatus(player: Player, altar: Block) {
        val settings = UnstableConfig.settings
        val status = inspectAltar(altar, settings.ritualLightThreshold)
        val window = midnightWindowText()
        player.sendMessage(t("altar_header"))
        player.sendMessage(
            t(
                "altar_time",
                arg("status", flag(status.timeOk)),
                arg("window", window),
                arg("time", formatWorldTime(altar.world.time)),
            )
        )
        player.sendMessage(
            t(
                "altar_redstone",
                arg("status", flag(status.redstoneOk)),
                arg("count", status.redstoneCount),
            )
        )
        player.sendMessage(
            t(
                "altar_grass",
                arg("status", flag(status.grassOk)),
                arg("missing", status.grassMissing),
            )
        )
        player.sendMessage(
            t(
                "altar_darkness",
                arg("status", flag(status.darknessOk)),
                arg("threshold", settings.ritualLightThreshold),
                arg("light", status.lightLevel),
            )
        )
        val blocker: Component = status.blocker?.let {
            t("altar_blocker", arg("y", it.y), arg("block", materialName(it.type)))
        } ?: Component.empty()
        player.sendMessage(
            t(
                "altar_moon",
                arg("status", flag(status.moonOk)),
                arg("blocker", blocker),
            )
        )
        when {
            status.valid -> player.sendMessage(t("altar_ready"))
            status.structureOk -> player.sendMessage(t("altar_only_time", arg("window", window)))
            else -> player.sendMessage(t("altar_not_ready"))
        }
    }

    // ---- 伪逆仪式：Shift+右键信标逐项提示 ----

    private fun sendPseudoStatus(player: Player, status: RitualStatus, center: Block) {
        player.sendMessage(t("pseudo_header"))
        if (!status.difficultyOk) player.sendMessage(t("pseudo_difficulty_peaceful"))
        when {
            status.inEnd -> player.sendMessage(t("pseudo_dimension_ok"))
            center.world.environment == World.Environment.NORMAL -> player.sendMessage(t("pseudo_dimension_overworld"))
            center.world.environment == World.Environment.NETHER -> player.sendMessage(t("pseudo_dimension_nether"))
            else -> player.sendMessage(t("pseudo_dimension_other", arg("world", center.world.name)))
        }
        player.sendMessage(t("pseudo_time_unlimited"))
        player.sendMessage(
            t(
                "pseudo_structure",
                arg("status", flag(status.formed)),
                arg("redstone", status.redstone),
                arg("string", status.string),
                arg("chests", status.chests),
            )
        )
        if (!status.formed) player.sendMessage(t("pseudo_structure_hint"))
        sendChestReport(player, status.north, "north")
        sendChestReport(player, status.east, "east")
        sendChestReport(player, status.south, "south")
        sendChestReport(player, status.west, "west")
        if (status.prepared) {
            player.sendMessage(t("pseudo_ready"))
            player.sendMessage(t("pseudo_ready_hint"))
        } else {
            player.sendMessage(t("pseudo_not_ready"))
        }
    }

    private fun sendChestReport(player: Player, report: ChestReport, direction: String) {
        val prefix = "pseudo_$direction"
        player.sendMessage(
            t(
                "${prefix}_line",
                arg("status", flag(report.ok)),
                arg("count", report.count),
            )
        )
        if (report.ok) return
        if (!report.present) {
            player.sendMessage(t("${prefix}_no_chest"))
            return
        }
        when (direction) {
            "north", "south" -> if (report.missingItems.isNotEmpty()) {
                val missing = joinNames(report.missingItems.map(::materialName))
                player.sendMessage(t("${prefix}_missing", arg("missing", missing)))
            }
            "east" -> {
                val current = if (report.currentEffects.isEmpty()) t("pseudo_east_no_effects")
                else joinNames(report.currentEffects)
                player.sendMessage(
                    t(
                        "pseudo_east_missing",
                        arg("missing", report.missingPotions),
                        arg("current", current),
                    )
                )
            }
            "west" -> {
                val missingClassic = if (report.missingClassicDiscs.isEmpty()) t("pseudo_west_no_classic")
                else joinNames(report.missingClassicDiscs.map(::materialName))
                player.sendMessage(
                    t(
                        "pseudo_west_missing",
                        arg("missing", report.missingDiscs),
                        arg("classic", missingClassic),
                    )
                )
            }
        }
    }

    // ---- 仪式查询入口 ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onShiftRightClickEnchantingTable(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick || !event.player.isSneaking) return
        val player = event.player
        val stack = player.inventory.itemInMainHand
        if (!DivisionSigilItem.isSigil(stack)) return
        val clicked = event.clickedBlock ?: return
        if (clicked.type != Material.ENCHANTING_TABLE) return
        when (DivisionSigilItem.stateOf(stack)) {
            DivisionSigilItem.STATE_INACTIVE -> sendAltarStatus(player, clicked)
            DivisionSigilItem.STATE_ACTIVE -> player.sendMessage(t("table_active"))
            else -> player.sendMessage(t("table_pseudo"))
        }
        // 阻止原版附魔台界面弹出，保证提示信息可见。
        event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onShiftRightClickBeacon(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick || !event.player.isSneaking) return
        val player = event.player
        val stack = player.inventory.itemInMainHand
        if (!DivisionSigilItem.isSigil(stack)) return
        val clicked = event.clickedBlock ?: return
        if (clicked.type != Material.BEACON) return
        when (DivisionSigilItem.stateOf(stack)) {
            DivisionSigilItem.STATE_INACTIVE -> player.sendMessage(t("beacon_inactive"))
            DivisionSigilItem.STATE_PSEUDO -> player.sendMessage(t("beacon_pseudo"))
            else -> {
                // 末地内首次交互时把信标登记为 Rebar 多方块核心；非末地只做原始方块校验并提示维度不符。
                val beacon = if (isEndWorld(clicked.world)) ensureRitualBeacon(clicked, player) else null
                sendPseudoStatus(player, inspectRitual(clicked, beacon), clicked)
            }
        }
        // 阻止原版信标界面弹出，保证提示信息可见。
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
                    if (inspectRitual(block, beacon).prepared) return beacon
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

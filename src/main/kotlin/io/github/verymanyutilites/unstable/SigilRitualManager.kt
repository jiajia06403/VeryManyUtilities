package io.github.verymanyutilites.unstable

import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Container
import org.bukkit.entity.EntityType
import org.bukkit.entity.IronGolem
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.PlayerDeathEvent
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
import kotlin.random.Random

/**
 * 分割徽章的获取与激活仪式（ExU 复古）。
 *
 * - 获取：地牢 / 要塞宝箱战利品注入，或凋灵稀有掉落，均为未激活状态；
 * - 激活：午夜在符合结构的泥土祭坛（附魔台 + 8 红石粉 + 外圈泥土 + 低亮度）上宰杀生物，
 *   落雷、土地转为诅咒之土，并激活背包内全部未激活徽章（256 次使用）；
 * - 伪逆：末地信标 + 四方位箱子校验 + 铁傀儡献祭 + 击杀 100 只增益怪物 → 无限耐久伪逆徽章。
 */
object SigilRitualManager : Listener {

    private data class RitualState(
        val owner: UUID,
        val beacon: Location,
        var started: Boolean = false,
        var kills: Int = 0,
        var spawned: Int = 0,
    )

    private val pseudoRituals = HashMap<UUID, RitualState>()
    private var task: BukkitTask? = null

    private val northItems = setOf(
        Material.STONE, Material.GLASS, Material.CHARCOAL, Material.GOLD_INGOT,
        Material.IRON_INGOT, Material.COOKED_PORKCHOP, Material.COOKED_BEEF,
        Material.TERRACOTTA, Material.COOKED_CHICKEN, Material.GREEN_DYE,
        Material.BAKED_POTATO, Material.COOKED_COD,
    )
    private val southBaseItems = setOf(
        Material.DIRT, Material.GRASS_BLOCK, Material.SAND, Material.GRAVEL, Material.CLAY,
    )
    private val altarRedstoneOffsets = listOf(
        -1 to -1, 0 to -1, 1 to -1,
        -1 to 0, 1 to 0,
        -1 to 1, 0 to 1, 1 to 1,
    )

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        pseudoRituals.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tickPseudoRituals() }, 20L, 20L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        pseudoRituals.clear()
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
            val killer = event.damageSource.causingEntity as? Player ?: return
            val ritual = pseudoRituals[killer.uniqueId] ?: return
            if (ritual.started || entity.location.distance(ritual.beacon) > 16.0) return
            ritual.started = true
            ritual.spawned = 0
            killAllRitualMobs(ritual.beacon.world)
            spawnWave(ritual)
            killer.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_started"))
        }
        // 午夜祭坛献祭：由玩家宰杀的生物 / 怪物（不含玩家自身）。
        if (entity is Player) return
        val killer = event.damageSource.causingEntity as? Player ?: return
        tryActivateAltar(entity.location, killer)
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onPlayerDeath(event: PlayerDeathEvent) {
        val id = event.entity.uniqueId
        if (pseudoRituals.remove(id) != null) {
            event.entity.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_failed"))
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

    // ---- 伪逆仪式 ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onShiftRightClickBeacon(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick || !event.player.isSneaking) return
        val player = event.player
        val held = player.inventory.itemInMainHand
        if (DivisionSigilItem.stateOf(held) != DivisionSigilItem.STATE_ACTIVE) return
        val clicked = event.clickedBlock ?: return
        if (clicked.type != Material.BEACON) return
        if (clicked.world.environment != World.Environment.THE_END) return
        if (pseudoRituals.containsKey(player.uniqueId)) return

        val chests = findRitualChests(clicked) ?: return
        if (!checkNorthChest(chests[0]) || !checkEastChest(chests[1]) ||
            !checkSouthChest(chests[2]) || !checkWestChest(chests[3])
        ) return

        pseudoRituals[player.uniqueId] = RitualState(player.uniqueId, clicked.location.clone())
        player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_ready"))
    }

    /** 按东南西北顺序返回信标外 4 个箱子。 */
    private fun findRitualChests(beacon: Block): List<Inventory>? {
        val offsets = listOf(0 to -2, 2 to 0, 0 to 2, -2 to 0)
        return offsets.map { (dx, dz) ->
            val state = beacon.getRelative(dx, 0, dz).state
            (state as? Container)?.inventory
        }.takeIf { it.all { inv -> inv != null } }?.map { it!! }
    }

    private fun checkNorthChest(inv: Inventory): Boolean {
        val items = inv.contents.filterNotNull().map { it.type }.toSet()
        return northItems.all { it in items }
    }

    private fun checkEastChest(inv: Inventory): Boolean {
        val potions = inv.contents.filterNotNull().filter {
            it.type in setOf(Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION)
        }
        // 12 种不同效果：以药水物品的数据组件区分。
        return potions.map { it.getData(io.papermc.paper.datacomponent.DataComponentTypes.POTION_CONTENTS)?.toString() }
            .toSet().size >= 12
    }

    private fun checkSouthChest(inv: Inventory): Boolean {
        val types = inv.contents.filterNotNull().map { it.type }.toSet()
        if (!southBaseItems.all { it in types }) return false
        val ores = types.count { it.name.endsWith("_ORE") || it == Material.ANCIENT_DEBRIS }
        return ores >= 9
    }

    private fun checkWestChest(inv: Inventory): Boolean {
        val discs = inv.contents.filterNotNull().map { it.type }
            .filter { it.name.startsWith("MUSIC_DISC_") }.toSet()
        return discs.size >= 12
    }

    private fun tickPseudoRituals() {
        val iterator = pseudoRituals.values.iterator()
        while (iterator.hasNext()) {
            val ritual = iterator.next()
            val player = Bukkit.getPlayer(ritual.owner)
            if (player == null || !player.isOnline) {
                iterator.remove()
                continue
            }
            val settings = UnstableConfig.settings
            if (!ritual.started) continue
            if (ritual.kills >= settings.pseudoKillRequired) {
                val converted = updateSigils(player) { stack ->
                    if (DivisionSigilItem.stateOf(stack) == DivisionSigilItem.STATE_ACTIVE) {
                        DivisionSigilItem.applyState(stack.clone(), DivisionSigilItem.STATE_PSEUDO, Int.MAX_VALUE)
                    } else null
                }
                if (converted > 0) player.sendMessage(Component.translatable("verymanyutilites.message.sigil.pseudo_done"))
                iterator.remove()
                continue
            }
            if (ritual.spawned < 24) spawnWave(ritual)
        }
    }

    private fun spawnWave(ritual: RitualState) {
        val world = ritual.beacon.world
        val settings = UnstableConfig.settings
        val remaining = (settings.pseudoKillRequired - ritual.kills) - ritual.spawned
        val count = minOf(24, remaining.coerceAtLeast(0))
        if (count == 0) return
        val types = listOf(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.ENDERMAN)
        repeat(count) {
            val angle = Random.nextDouble() * Math.PI * 2
            val radius = 4.0 + Random.nextDouble() * 10.0
            val loc = Location(
                world,
                ritual.beacon.x + 0.5 + Math.cos(angle) * radius,
                ritual.beacon.y + 1.0,
                ritual.beacon.z + 0.5 + Math.sin(angle) * radius,
            )
            val clazz = types.random().entityClass?.asSubclass(org.bukkit.entity.LivingEntity::class.java) ?: return@repeat
            val entity = world.spawn(loc, clazz)
            entity.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 200, 1))
            entity.persistentDataContainer.set(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE, 1)
            ritual.spawned++
        }
    }

    private fun killAllRitualMobs(world: World) {
        for (entity in world.entities) {
            if (entity.persistentDataContainer.has(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE)) {
                entity.remove()
            }
        }
    }

    /** 统计并清理伪逆仪式生成的增益怪物击杀。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onRitualMobDeath(event: EntityDeathEvent) {
        val entity = event.entity
        if (!entity.persistentDataContainer.has(VmuKeys.PSEUDO_RITUAL_MOB, PersistentDataType.BYTE)) return
        val killer = event.damageSource.causingEntity as? Player ?: return
        val ritual = pseudoRituals[killer.uniqueId] ?: return
        ritual.kills++
        ritual.spawned = (ritual.spawned - 1).coerceAtLeast(0)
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

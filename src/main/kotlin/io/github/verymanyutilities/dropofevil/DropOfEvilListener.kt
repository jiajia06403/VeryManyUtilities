package io.github.verymanyutilities.dropofevil

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.cursed.CursedEarthBlock
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.plugin.Plugin
import kotlin.random.Random

/**
 * 邪恶点滴的两个监听器职责：
 *
 * 1. **凋灵骷髅掉落**（[onEntityDeath]）：凋灵骷髅死亡时按 `drop-chance` + 抢夺等级 × `looting-bonus`
 *    的几率掉落 1 个邪恶点滴（ExU2 为 `RandomChanceWithLooting(0.1, 0.1)`）；默认只在被玩家击杀时掉落
 *    （`require-player-kill`，与原版头颅类掉落一致），抢夺等级取自击杀者主手武器。
 * 2. **右键腐化**（[onInteract]）：主手持有邪恶点滴右键泥土或草方块时，把点击的方块及其周围
 *    `convert-radius` / `convert-vertical-up` / `convert-vertical-down` 范围内符合条件的泥土 / 草方块
 *    转换为诅咒之土（近似 ExU2 `BlockCursedEarth.startFastSpread` 的 `(-1,-2,-1)..(1,2,1)` 一次性快速蔓延，
 *    后续继续蔓延由现有 [io.github.verymanyutilities.cursed.CursedEarthManager] 的随机刻完成）。
 *    潜行时只腐化点击的那一格；对其余方块不拦截原版交互；不处理刷怪笼（不实现重构的刷怪笼）。
 */
object DropOfEvilListener : Listener {

    private val random = Random.Default

    /** 注册 / 重复注册（先反注册，避免重载时监听器叠加）。 */
    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    // ---- 凋灵骷髅掉落 ----

    @EventHandler(priority = EventPriority.NORMAL)
    fun onEntityDeath(event: EntityDeathEvent) {
        val entity = event.entity
        if (entity.type != EntityType.WITHER_SKELETON) return

        val settings = DropOfEvilConfig.settings
        if (settings.dropChance <= 0.0 && settings.lootingBonus <= 0.0) return

        val killer = entity.killer
        if (settings.requirePlayerKill && killer == null) return

        val looting = killer?.let(::lootingLevel) ?: 0
        val chance = settings.dropChanceFor(looting)
        if (chance <= 0.0 || random.nextDouble() >= chance) return

        val drop = RebarRegistry.ITEMS[VmuKeys.DROP_OF_EVIL]?.createNewItemStack() ?: return
        event.drops.add(drop)
    }

    /** 击杀者主手武器的抢夺等级（空手 / 无附魔为 0）。 */
    @Suppress("DEPRECATION")
    private fun lootingLevel(player: Player): Int {
        val weapon = player.inventory.getItem(EquipmentSlot.HAND)
        if (weapon.type.isAir) return 0
        return weapon.getEnchantmentLevel(Enchantment.LOOTING).coerceAtLeast(0)
    }

    // ---- 右键腐化 ----

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun onInteract(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        val clicked = event.clickedBlock ?: return
        if (!DropOfEvilItem.isDropOfEvil(event.item)) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return
        // 只处理可转换的目标（泥土 / 草方块，且不是其它 Rebar 方块）；其它方块（含刷怪笼）不拦截原版。
        if (!isConvertible(clicked)) return
        if (event.useItemInHand() == Event.Result.DENY) return

        // 从这一刻起由本监听接管这次右键，不再触发原版物品 / 方块交互。
        event.setUseItemInHand(Event.Result.DENY)
        event.setUseInteractedBlock(Event.Result.DENY)

        if (!isCursedEarthAvailable()) {
            player.sendActionBar(
                Component.translatable("verymanyutilities.message.drop_of_evil.cursed_earth_disabled")
            )
            return
        }

        val converted = convertBlocks(player, clicked)
        if (converted <= 0) {
            player.sendActionBar(Component.translatable("verymanyutilities.message.drop_of_evil.failed"))
            return
        }

        if (player.gameMode != GameMode.CREATIVE) consumeOne(player)
        player.swingHand(EquipmentSlot.HAND)

        val center = clicked.location.add(0.5, 0.5, 0.5)
        clicked.world.playSound(center, Sound.BLOCK_NETHERRACK_PLACE, SoundCategory.BLOCKS, 1.0f, 0.5f)
        player.sendActionBar(
            Component.translatable(
                "verymanyutilities.message.drop_of_evil.converted",
                RebarArgument.of("count", converted),
            )
        )
    }

    /** 创造模式下不消耗；其余模式主手数量减 1。 */
    private fun consumeOne(player: Player) {
        val held = player.inventory.getItem(EquipmentSlot.HAND)
        if (held.type.isAir) return
        val remaining = held.amount - 1
        if (remaining <= 0) {
            player.inventory.setItem(EquipmentSlot.HAND, null)
        } else {
            held.amount = remaining
            player.inventory.setItem(EquipmentSlot.HAND, held)
        }
    }

    /** 诅咒之土模块是否启用且已注册（禁用时安全跳过并提示，不抛异常）。 */
    private fun isCursedEarthAvailable(): Boolean =
        VmuEnabled.isEnabled(VmuKeys.CURSED_EARTH) && VmuKeys.CURSED_EARTH in RebarRegistry.BLOCKS

    /** 只有原版默认泥土与草方块可被腐化（与 ExU2 一致，不含砂土 / 缠根泥土 / 灰化土等变体）。 */
    private fun isConvertible(block: Block): Boolean =
        (block.type == Material.DIRT || block.type == Material.GRASS_BLOCK) && !BlockStorage.isRebarBlock(block)

    /**
     * 执行一次「快速蔓延」：先转换点击的那一格，再在配置的盒形范围内按随机顺序转换其它符合条件的方块。
     * 潜行时只转换点击的那一格。返回实际转换成功的方块数（0 表示失败，不应消耗物品）。
     */
    private fun convertBlocks(player: Player, clicked: Block): Int {
        if (!tryConvert(clicked)) return 0
        var converted = 1
        if (player.isSneaking) return converted

        val settings = DropOfEvilConfig.settings
        val world = clicked.world
        val targets = ArrayList<Block>()
        for (dx in -settings.convertRadius..settings.convertRadius) {
            for (dy in -settings.convertVerticalDown..settings.convertVerticalUp) {
                for (dz in -settings.convertRadius..settings.convertRadius) {
                    if (dx == 0 && dy == 0 && dz == 0) continue
                    val y = clicked.y + dy
                    if (y < world.minHeight || y >= world.maxHeight) continue
                    val target = world.getBlockAt(clicked.x + dx, y, clicked.z + dz)
                    targets.add(target)
                }
            }
        }
        targets.shuffle(random)
        for (target in targets) {
            if (converted >= DropOfEvilConfig.MAX_CONVERTED_BLOCKS) break
            if (!world.worldBorder.isInside(target.location)) continue
            if (!isConvertible(target)) continue
            // 近似 ExU2「上方方块 lightOpacity ≤ 2」：上方是不遮挡方块时才蔓延到该格。
            if (settings.requireOpenAbove && target.getRelative(BlockFace.UP).type.isOccluding()) continue
            if (tryConvert(target)) converted++
        }
        return converted
    }

    /**
     * 用 `BlockStorage.placeBlock` 把目标替换为诅咒之土。
     *
     * Rebar 的 `placeBlock` 会同步触发 `RebarBlockPlaceEvent`，[io.github.verymanyutilities.cursed.CursedEarthManager]
     * 正是靠该事件登记新放置的诅咒之土，因此放置后的方块会正常参与刷怪、蔓延与光照退化，不会成为幽灵方块。
     */
    private fun tryConvert(block: Block): Boolean {
        val placed = runCatching {
            BlockStorage.placeBlock(block, VmuKeys.CURSED_EARTH)
        }.onFailure { error ->
            VeryManyUtilitiesAddon.instance.logger.warning(
                "放置诅咒之土失败（${block.world.name} ${block.x},${block.y},${block.z}）: ${error.message}"
            )
        }.getOrNull() ?: return false
        if (placed !is CursedEarthBlock) return false
        // 腐化的视觉反馈：每格少量深色烟雾粒子。
        block.world.spawnParticle(
            Particle.SMOKE,
            block.location.add(0.5, 0.6, 0.5),
            3,
            0.25,
            0.25,
            0.25,
            0.01,
        )
        return true
    }
}

package io.github.verymanyutilities.glasscutter

import org.bukkit.GameMode
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin

/**
 * 玻璃切割刀监听：完整采集玻璃（破坏掉落）。
 *
 * ExU2 在破坏玻璃前临时给切割刀附加精准采集、离开玻璃时移除，使玻璃类方块掉落自身。
 * 这里用等价且更安全的方式实现：在 [BlockBreakEvent] 的 `MONITOR`（事件已确认不被取消）阶段，
 * 手持玻璃切割刀破坏玻璃类方块（[GlassCutterItem.isGlass]）时关闭原版掉落并手动掉落方块自身。
 * 创造模式不处理（与 ExU2 一致：创造模式不附加精准采集）；其余方块完全不受影响。
 * 耐久由原版工具逻辑消耗（切割刀的 TOOL 规则对玻璃类方块 `correct_for_drops = true`、每次 1 点）。
 *
 * （原「末影珍珠 + 玻璃切割刀 → 末影碎片」合成监听已随末影碎片移除。）
 */
object GlassCutterListener : Listener {

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val material = event.block.type
        if (!GlassCutterItem.isGlass(material)) return

        val player = event.player
        if (player.gameMode == GameMode.CREATIVE) return
        if (!GlassCutterItem.isCutter(player.inventory.itemInMainHand)) return
        // 其它插件已经关闭掉落时不擅自补掉落，避免与保护 / 自动采集插件冲突。
        if (!event.isDropItems) return

        event.isDropItems = false
        event.block.world.dropItemNaturally(
            event.block.location.add(0.5, 0.5, 0.5),
            ItemStack(material),
        )
    }
}

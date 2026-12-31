package io.github.verymanyutilities.scanner

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.util.isChunkLoaded
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockRedstoneEvent
import org.bukkit.plugin.Plugin

/**
 * 扫描仪事件监听器：把物理观察者方块的输出状态牢牢固定在 [ScannerBlock] 手里。
 *
 * 原版 `ObserverBlock.tick` 在计划刻到期时想切换 `POWERED`（正面邻居变化 2 游戏刻后自动点亮脉冲，
 * 或点亮 2 游戏刻后自动熄灭）前，会经 `CraftEventFactory.callBinaryRedstoneChange` 触发
 * [BlockRedstoneEvent]，并仅在事件最终 `newCurrent` 等于原版目标值时才会真正写方块状态。
 * 这里把扫描仪方块的 `newCurrent` 改回它当前的实际输出等级（15 / 0），原版 `tick` 随即提前返回：
 * - 未设定目标或正面不匹配时，不会因正面邻居变化产生误脉冲；
 * - 已输出时也不会被原版自动熄灭。
 *
 * 扫描仪自身写 `POWERED` 是直接写方块数据，不经过 `ObserverBlock.tick`，不会触发本事件。
 */
object ScannerListener : Listener {

    fun initialize(plugin: Plugin) {
        // 支持重复初始化：先反注册旧的监听器，避免重复触发。
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onBlockRedstone(event: BlockRedstoneEvent) {
        val block = event.block
        if (!block.isChunkLoaded) return
        val scanner = BlockStorage.get(block) as? ScannerBlock ?: return
        val current = scanner.currentPower
        if (event.newCurrent != current) {
            event.newCurrent = current
        }
    }
}

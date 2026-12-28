package io.github.verymanyutilities.tpsmeter

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.verymanyutilities.redstone.setTargetPower
import org.bukkit.Bukkit
import org.bukkit.Server
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer
import kotlin.math.floor
import kotlin.math.min

/**
 * TPS 计量器（移植 Utilitarian `TPSMeter`）。
 *
 * 物理载体为原版标靶（`Material.TARGET`，`AnaloguePowerable.power` 0..15）：
 * 26.3 中标靶的 `getSignal` 与方向无关，直接返回 `power`，对六个方向发射对应等级的弱充能，
 * 且不会被邻居更新 / 随机刻重置；标靶被弹射物击打由 `RedstoneListener` 拦截。
 *
 * 每 100 游戏刻（5 秒）采样一次 Paper 的 100 tick 滚动平均耗时（`server.tickTimes`），
 * 计算出 TPS 后映射为 0..15 级红石信号：
 * `power = floor(15 * min(1000 / meanTickMs, 20) / 20)`。
 * Utilitarian 原版按维度采样 `getTickTime(dimension)`，Paper API 不暴露维度级 tick 耗时，
 * 因此这里使用服务端全局滚动窗口，采样长度与间隔均与原版一致。
 */
class TpsMeterBlock : RebarBlock, TickingRebarBlock {

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        setTickInterval(UPDATE_INTERVAL)
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        setTickInterval(UPDATE_INTERVAL)
    }

    override fun postInitialise() {
        // 放置 / 区块加载后立即同步一次，避免刚放下时输出 0 或残留旧值。
        block.setTargetPower(computePower(Bukkit.getServer()))
    }

    override fun tick() {
        block.setTargetPower(computePower(Bukkit.getServer()))
    }

    internal companion object {

        /** 与 Utilitarian `tickCounter >= 100` 一致：每 100 游戏刻刷新一次。 */
        const val UPDATE_INTERVAL = 100

        /** 满 TPS 对应的最大红石信号等级。 */
        const val MAX_POWER = 15

        /** 依据 Paper 最近 100 tick 的平均耗时计算红石输出等级（0..15）。 */
        fun computePower(server: Server): Int {
            val times = server.tickTimes
            if (times.isEmpty()) return MAX_POWER
            var sum = 0L
            for (nanos in times) sum += nanos
            val meanMs = sum / times.size / 1_000_000.0
            val tps = if (meanMs <= 0.0) 20.0 else min(1000.0 / meanMs, 20.0)
            return floor(tps / 20.0 * MAX_POWER).toInt().coerceIn(0, MAX_POWER)
        }
    }
}

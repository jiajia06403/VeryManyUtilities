package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.verymanyutilities.VmuKeys
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 方块更新检测器（普通 BUD，移植 ExU `BlockBUD` 的 meta 0/1/2 状态机）。
 *
 * 行为（灵敏度增强版）：
 * - 完全事件驱动（不轮询）：由 [RedstoneListener] 分发相邻方块的「变化」事件，收到后立即输出
 *   15 级红石脉冲（`pulseTicks`，默认 1 游戏刻）；
 * - 脉冲期间再次收到变化会刷新脉冲时长（输出保持 15，可重触发的单稳态），不会漏掉更新；
 * - 脉冲结束后默认冷却 3 游戏刻（`cooldownTicks = 3`，与 ExU 一致；设为 0 则不冷却）；冷却期间的变化
 *   会被记下（`pendingTrigger`），冷却结束的瞬间立刻补发一次脉冲，而不是丢弃；
 * - 相邻的 BUD 类方块（普通 / 高级）彼此忽略，不互相触发。
 *
 * 物理载体为标靶方块（`Material.TARGET`）：mode == 1 时 `power = 15`，其余时刻为 0。
 * 状态持久化到 `BUD_MODE`（BYTE）与 `BUD_STATE_UNTIL`（LONG，当前状态结束的 `world.gameTime`）。
 */
class BudBlock : RebarBlock, TickingRebarBlock {

    /** 0 空闲 / 1 脉冲输出中 / 2 冷却中。 */
    internal var mode: Int = BUD_MODE_IDLE

    /** 当前状态结束（mode 1 为脉冲结束，mode 2 为冷却结束）的 `world.gameTime`。 */
    internal var stateUntil: Long = 0L

    /** 冷却期间是否收到过更新：冷却结束后立即补发脉冲（不持久化，随加载重置）。 */
    private var pendingTrigger: Boolean = false

    /** 正在写自身输出：忽略这次写入同步引发的邻居物理事件，避免自触发循环。 */
    private var writingOutput: Boolean = false

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        setTickInterval(1)
        mode = BUD_MODE_IDLE
        stateUntil = 0L
        block.setTargetPower(0)
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        setTickInterval(1)
        mode = pdc.get(VmuKeys.BUD_MODE, PersistentDataType.BYTE)
            ?.toInt()
            ?.takeIf { it in BUD_MODE_IDLE..BUD_MODE_COOLDOWN }
            ?: BUD_MODE_IDLE
        stateUntil = pdc.get(VmuKeys.BUD_STATE_UNTIL, PersistentDataType.LONG) ?: 0L
    }

    override fun postLoad() {
        val now = block.world.gameTime
        val settings = BudConfig.settings
        when (mode) {
            BUD_MODE_PULSE -> {
                if (now >= stateUntil) {
                    // 区块卸载 / 服务器关闭期间脉冲已结束：关输出并按配置进入冷却或空闲。
                    block.setTargetPower(0)
                    enterAfterPulse(now, settings)
                } else {
                    // 脉冲尚未结束：恢复物理输出，由后续 tick 正常收尾。
                    block.setTargetPower(TARGET_MAX_POWER)
                }
            }

            BUD_MODE_COOLDOWN -> {
                block.setTargetPower(0)
                if (now >= stateUntil) {
                    mode = BUD_MODE_IDLE
                    stateUntil = 0L
                }
            }

            else -> {
                mode = BUD_MODE_IDLE
                stateUntil = 0L
                block.setTargetPower(0)
            }
        }
    }

    override fun write(pdc: PersistentDataContainer) {
        pdc.set(VmuKeys.BUD_MODE, PersistentDataType.BYTE, mode.toByte())
        pdc.set(VmuKeys.BUD_STATE_UNTIL, PersistentDataType.LONG, stateUntil)
    }

    override fun tick() {
        val now = block.world.gameTime
        when (mode) {
            BUD_MODE_PULSE -> if (now >= stateUntil) {
                // 先写输出（此刻仍为 PULSE 且 writingOutput 生效），再切换状态，避免自触发。
                writePower(0)
                enterAfterPulse(now, BudConfig.settings)
            }

            BUD_MODE_COOLDOWN -> if (now >= stateUntil) {
                if (pendingTrigger) {
                    pendingTrigger = false
                    startPulse(now)
                } else {
                    mode = BUD_MODE_IDLE
                    stateUntil = 0L
                }
            }
        }
    }

    /**
     * 相邻方块发生变化时由 [RedstoneListener] 调用（事件驱动的即时响应）。
     *
     * - 空闲：立刻开始脉冲；
     * - 脉冲中：刷新脉冲时长，输出继续维持 15，不丢更新；
     * - 冷却中：记为待触发，冷却结束立即补发，不丢更新。
     */
    internal fun tryTrigger() {
        if (writingOutput) return
        val now = block.world.gameTime
        when (mode) {
            BUD_MODE_PULSE -> {
                val until = now + BudConfig.settings.pulseTicks
                if (until > stateUntil) stateUntil = until
            }

            BUD_MODE_COOLDOWN -> pendingTrigger = true
            else -> startPulse(now)
        }
    }

    private fun startPulse(now: Long) {
        mode = BUD_MODE_PULSE
        stateUntil = now + BudConfig.settings.pulseTicks
        pendingTrigger = false
        writePower(TARGET_MAX_POWER)
    }

    /** 脉冲收尾：默认无冷却直接空闲；配置了冷却才进入冷却状态。 */
    private fun enterAfterPulse(now: Long, settings: BudConfig.Settings) {
        if (settings.cooldownTicks > 0L) {
            mode = BUD_MODE_COOLDOWN
            stateUntil = now + settings.cooldownTicks
        } else {
            mode = BUD_MODE_IDLE
            stateUntil = 0L
        }
    }

    private fun writePower(power: Int) {
        writingOutput = true
        try {
            block.setTargetPower(power)
        } finally {
            writingOutput = false
        }
    }
}

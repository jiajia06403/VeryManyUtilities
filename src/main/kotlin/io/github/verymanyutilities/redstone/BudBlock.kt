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
 * 与原版一致：
 * - 触发来源是相邻方块的状态「变化」（事件驱动，不轮询），由 [RedstoneListener] 统一分发；
 * - 触发后输出 15 级红石脉冲（`pulseTicks`，默认 2 tick，对应原版 tickRate = 2），
 *   随后进入冷却（`cooldownTicks`，默认 60 tick = 3 秒）；
 * - 冷却期间（mode 1 / 2）不再响应任何变化；只有 mode 0 空闲时才能再次触发。
 *
 * 物理载体为标靶方块（`Material.TARGET`）：mode == 1 时 `power = 15`，其余时刻为 0。
 * 状态持久化到 `BUD_MODE`（BYTE）与 `BUD_STATE_UNTIL`（LONG，当前状态结束的 `world.gameTime`）。
 */
class BudBlock : RebarBlock, TickingRebarBlock {

    /** 0 空闲 / 1 脉冲输出中 / 2 冷却中。 */
    internal var mode: Int = BUD_MODE_IDLE

    /** 当前状态结束（mode 1 为脉冲结束，mode 2 为冷却结束）的 `world.gameTime`。 */
    internal var stateUntil: Long = 0L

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
        when (mode) {
            BUD_MODE_PULSE -> {
                if (now >= stateUntil) {
                    // 区块卸载 / 服务器关闭期间脉冲已结束：关输出并进入冷却。
                    block.setTargetPower(0)
                    mode = BUD_MODE_COOLDOWN
                    stateUntil = now + BudConfig.settings.cooldownTicks
                } else {
                    // 脉冲尚未结束：恢复物理输出，由后续 tick 正常收尾。
                    block.setTargetPower(TARGET_MAX_POWER)
                }
            }

            BUD_MODE_COOLDOWN -> block.setTargetPower(0)
            else -> {
                mode = BUD_MODE_IDLE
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
                block.setTargetPower(0)
                mode = BUD_MODE_COOLDOWN
                stateUntil = now + BudConfig.settings.cooldownTicks
            }

            BUD_MODE_COOLDOWN -> if (now >= stateUntil) {
                mode = BUD_MODE_IDLE
            }
        }
    }

    /**
     * 相邻方块发生变化时由 [RedstoneListener] 调用：仅空闲状态（mode 0）触发一次脉冲。
     *
     * 先切到 mode 1 再写物理 `power = 15`，这样写方块数据引发的 `BlockPhysicsEvent` 中
     * 该 BUD 已是脉冲状态，不会重复触发。
     */
    internal fun tryTrigger() {
        if (mode != BUD_MODE_IDLE) return
        val now = block.world.gameTime
        mode = BUD_MODE_PULSE
        stateUntil = now + BudConfig.settings.pulseTicks
        block.setTargetPower(TARGET_MAX_POWER)
    }
}

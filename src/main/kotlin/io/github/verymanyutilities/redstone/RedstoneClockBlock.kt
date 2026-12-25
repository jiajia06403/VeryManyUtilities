package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.verymanyutilities.VmuKeys
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 红石钟（忠实移植 ExU 1.2.13 的 `BlockTimer`）。
 *
 * 原版没有 TileEntity，只有方块 metadata 状态机 + 计划刻：
 * - `mode == 0`（空闲）：等待下一次脉冲（计划刻到期时输出脉冲）；
 * - `mode == 1`（脉冲输出中）：标靶 `power = 15`，2 tick 后计划刻到期时关断；
 * - `mode == 2`（被外部红石信号禁用）：输出恒为 0，外部信号消失后 20 tick 重新开始。
 *
 * 原版语义与本实现的对应关系：
 * - `world.scheduleBlockUpdate(x, y, z, this, delay)` → [scheduleIn]：同一时刻只保留一个计划刻，
 *   「更早者生效」（已到期 / 过去的旧值同样视为更早），对应原版多钟共用红石线时互相干扰、
 *   频率变快且不稳定的来源；这里不添加任何随机抖动或额外限频；
 * - `onBlockAdded` 计划 `20 - 2 = 18` tick 后第一次脉冲；
 * - `updateTick` 到期后先消费计划刻，再按当前模式决定下一次计划刻；
 * - `onNeighborBlockChange` → 每 tick 采样 [Block.maxReceivedPower]，完成 `mode 2 → 0`（重新计划 20 tick）
 *   与 `mode 0 → 2`（保留已有计划刻）的迁移。
 *
 * 状态持久化在 Rebar 方块 PDC：`REDSTONE_CLOCK_MODE`（BYTE）与 `REDSTONE_CLOCK_NEXT_TICK`（LONG）。
 * 所有时间统一使用 `world.gameTime`（不能用 `world.fullTime`：关闭昼夜循环 / 时钟暂停时会冻结）。
 */
class RedstoneClockBlock : RebarBlock, TickingRebarBlock {

    /** 0 空闲 / 1 脉冲输出中 / 2 被外部红石信号禁用。 */
    internal var mode: Int = MODE_IDLE

    /** 下一次计划刻到期的 `world.gameTime`；-1 表示当前没有计划刻。 */
    internal var nextTickAt: Long = -1L

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        setTickInterval(1)
        mode = MODE_IDLE
        // 对应原版 onBlockAdded：放置后 18 tick 触发首次脉冲。
        nextTickAt = block.world.gameTime + INITIAL_DELAY
        block.setTargetPower(0)
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        setTickInterval(1)
        val now = block.world.gameTime
        val savedMode = pdc.get(VmuKeys.REDSTONE_CLOCK_MODE, PersistentDataType.BYTE)
            ?.toInt()
            ?.takeIf { it in MODE_IDLE..MODE_DISABLED }
        val savedNextTick = pdc.get(VmuKeys.REDSTONE_CLOCK_NEXT_TICK, PersistentDataType.LONG)
        if (savedMode == null || savedNextTick == null) {
            // 旧数据缺少状态：按新放置的时钟继续（空闲，18 tick 后首次脉冲）。
            mode = MODE_IDLE
            nextTickAt = now + INITIAL_DELAY
        } else {
            mode = savedMode
            // 保留保存的计划刻（含已过期的值：下一次 tick 会立即按原版语义消费）。
            nextTickAt = savedNextTick
        }
    }

    override fun postLoad() {
        // 物理标靶的 power 必须与逻辑状态一致（例如区块卸载期间被改写过或状态保存有偏差）。
        block.setTargetPower(if (mode == MODE_PULSE) TARGET_MAX_POWER else 0)
    }

    override fun write(pdc: PersistentDataContainer) {
        pdc.set(VmuKeys.REDSTONE_CLOCK_MODE, PersistentDataType.BYTE, mode.toByte())
        pdc.set(VmuKeys.REDSTONE_CLOCK_NEXT_TICK, PersistentDataType.LONG, nextTickAt)
    }

    override fun tick() {
        val now = block.world.gameTime
        val input = block.maxReceivedPower() > 0

        // 对应原版 onNeighborBlockChange：
        // meta 2 且 p 变为 false → meta 0，并在 20 tick 后重新计划一次脉冲；
        // meta 0 且 p 为 true → meta 2（不取消已有计划刻；此时输出本就为 0）。
        if (mode == MODE_DISABLED && !input) {
            mode = MODE_IDLE
            scheduleIn(now, RESTART_DELAY)
        }
        if (mode == MODE_IDLE && input) {
            mode = MODE_DISABLED
        }

        // 对应原版 updateTick：计划刻到期后先消费（置 -1），再决定下一次计划刻。
        if (nextTickAt >= 0 && now >= nextTickAt) {
            nextTickAt = -1L
            when (mode) {
                MODE_PULSE -> {
                    // meta 1 → 0：先关输出（applyPhysics = true 让红石线同步更新），mode 归 0。
                    block.setTargetPower(0)
                    mode = MODE_IDLE
                    // 关输出之后再采样输入，避免被自己刚刚点亮的红石线误判为外部信号。
                    if (block.maxReceivedPower() > 0) {
                        mode = MODE_DISABLED
                    } else {
                        scheduleIn(now, PULSE_GAP)
                    }
                }

                MODE_IDLE -> {
                    // meta 0 → 1：输出 15 级脉冲，2 tick 后关断（脉冲 2 tick、周期 20 tick）。
                    mode = MODE_PULSE
                    block.setTargetPower(TARGET_MAX_POWER)
                    scheduleIn(now, PULSE_DURATION)
                }

                // MODE_DISABLED：原版 updateTick 对 meta 2 没有任何分支，丢弃本次计划刻即可。
                else -> Unit
            }
        }
    }

    /**
     * 对应原版 `world.scheduleBlockUpdate`：新的计划时间若早于现有计划（或当前没有计划）则覆盖。
     *
     * 已到期 / 过去的旧值也按「更早」处理（`target < nextTickAt` 为 false），从而保留旧值，
     * 使其在当前 tick 被立即消费——这正是原版计划刻队列「更早者生效」的语义。
     */
    private fun scheduleIn(now: Long, delay: Long) {
        val target = now + delay
        if (nextTickAt < 0 || target < nextTickAt) {
            nextTickAt = target
        }
    }

    internal companion object {
        const val MODE_IDLE = 0
        const val MODE_PULSE = 1
        const val MODE_DISABLED = 2

        /** 原版 `getTickRate(metadata) - 2` = 20 - 2：放置后 / 每个周期关断后到下一次脉冲的间隔。 */
        const val INITIAL_DELAY = 18L
        const val PULSE_GAP = 18L

        /** 原版 meta 0 → 1 后计划 2 tick 关断：脉冲持续 2 tick。 */
        const val PULSE_DURATION = 2L

        /** 原版外部信号消失（meta 2 → 0）后计划 `getTickRate` = 20 tick 重新开始。 */
        const val RESTART_DELAY = 20L
    }
}

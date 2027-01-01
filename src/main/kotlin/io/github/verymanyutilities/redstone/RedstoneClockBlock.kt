package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VmuKeys
import net.kyori.adventure.text.Component
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 红石钟（忠实移植 ExU 1.2.13 的 `BlockTimer`，交互参考 Utilitarian 红石钟）。
 *
 * 原版没有 TileEntity，只有方块 metadata 状态机 + 计划刻：
 * - `mode == 0`（空闲）：等待下一次脉冲（计划刻到期时输出脉冲）；
 * - `mode == 1`（脉冲输出中）：标靶 `power = 15`，1 游戏刻后计划刻到期时关断；
 * - `mode == 2`（被外部红石信号禁用）：输出恒为 0，外部信号消失后按完整周期重新开始。
 *
 * 原版语义与本实现的对应关系：
 * - `world.scheduleBlockUpdate(x, y, z, this, delay)` → [scheduleIn]：同一时刻只保留一个计划刻，
 *   「更早者生效」（已到期 / 过去的旧值同样视为更早），对应原版多钟共用红石线时互相干扰、
 *   频率变快且不稳定的来源；这里不添加任何随机抖动或额外限频；
 * - `onBlockAdded` 计划 `周期 - 2` tick 后第一次脉冲；
 * - `updateTick` 到期后先消费计划刻，再按当前模式决定下一次计划刻；
 * - `onNeighborBlockChange` → 每 tick 采样 [Block.maxReceivedPower]，完成 `mode 2 → 0`（重新计划一个周期）
 *   与 `mode 0 → 2`（保留已有计划刻）的迁移。
 *
 * 频率（[rate]）：
 * - 含义与 Utilitarian 一致：完整周期 = 2 × rate 游戏刻，默认 10（20 游戏刻 = 1 秒周期），脉冲固定 1 游戏刻；
 * - 空手右键：rate +1（潜行 +10），超过上限 100 或低于下限时回到可调节下限（默认 5，见 [RedstoneClockConfig]）；
 * - 左键点击：仅提示当前频率，不拦截正常挖掘；
 * - 调整后立即生效：空闲时把已排定的下一次脉冲平移相应间隔（已超时则在下一 tick 立即触发），
 *   脉冲输出中不改变本次关断时刻；被外部信号禁用时按周期差值平移保留的计划刻。
 *
 * 状态持久化在 Rebar 方块 PDC：`REDSTONE_CLOCK_MODE`（BYTE）、`REDSTONE_CLOCK_NEXT_TICK`（LONG）
 * 与 `REDSTONE_CLOCK_RATE`（INTEGER）。所有时间统一使用 `world.gameTime`
 * （不能用 `world.fullTime`：关闭昼夜循环 / 时钟暂停时会冻结）。
 *
 * 客户端外观（资源包，与 ExU2 1.10.2 的表盘机制一致）：通过 [getBlockTextureProperties]
 * 暴露两个自定义方块贴图属性——`phase=0..19`（表盘当前帧）与 `clock=on|disabled`
 * （被外部红石信号禁用时为 disabled）。ExU2 的 `TextureRedstoneClock` 让表盘贴图每
 * 游戏刻前进一帧，指针在每个红石周期内匀速转满一圈、帧 0 恰在脉冲开始时刻，因此
 * 指针与真实脉冲输出严格同步；本实现把同样的匀速旋转锚定到自己的脉冲时刻表
 * （[nextTickAt] / [rate]）上，每 tick 折算当前帧，相位变化时调用
 * [refreshBlockTextureItem] 刷新。禁用时 ExU2 整体切换为静态的 redstone_clock_off
 * 贴图、表盘冻结，本实现同样如此。未安装资源包时该属性无效果，仍显示原版载体方块。
 */
class RedstoneClockBlock : RebarBlock, TickingRebarBlock, InteractRebarBlockHandler {

    /** 0 空闲 / 1 脉冲输出中 / 2 被外部红石信号禁用。 */
    internal var mode: Int = MODE_IDLE

    /** 下一次计划刻到期的 `world.gameTime`；-1 表示当前没有计划刻。 */
    internal var nextTickAt: Long = -1L

    /** 频率（半周期 tick 数）：完整周期 = 2 × [rate] tick。默认 10（20 tick 周期）。 */
    internal var rate: Int = RedstoneClockConfig.clampRate(RedstoneClockConfig.DEFAULT_RATE)

    /** 当前表盘帧（0–19）：仅在变化时刷新贴图属性，禁用期间冻结不动。 */
    private var lastDialFrame = 0

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        setTickInterval(1)
        mode = MODE_IDLE
        rate = RedstoneClockConfig.clampRate(RedstoneClockConfig.DEFAULT_RATE)
        // 对应原版 onBlockAdded：放置后 `周期 - 脉冲时长` 游戏刻触发首次脉冲（默认 19 游戏刻）。
        nextTickAt = block.world.gameTime + RedstoneClockConfig.gapTicks(rate)
        block.setTargetPower(0)
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        setTickInterval(1)
        val now = block.world.gameTime
        val savedRate = pdc.get(VmuKeys.REDSTONE_CLOCK_RATE, PersistentDataType.INTEGER)
        rate = RedstoneClockConfig.clampRate(savedRate ?: RedstoneClockConfig.DEFAULT_RATE)
        val savedMode = pdc.get(VmuKeys.REDSTONE_CLOCK_MODE, PersistentDataType.BYTE)
            ?.toInt()
            ?.takeIf { it in MODE_IDLE..MODE_DISABLED }
        val savedNextTick = pdc.get(VmuKeys.REDSTONE_CLOCK_NEXT_TICK, PersistentDataType.LONG)
        if (savedMode == null || savedNextTick == null) {
            // 旧数据缺少状态：按新放置的时钟继续（空闲，`周期 - 脉冲时长` 游戏刻后首次脉冲）。
            mode = MODE_IDLE
            nextTickAt = now + RedstoneClockConfig.gapTicks(rate)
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
        pdc.set(VmuKeys.REDSTONE_CLOCK_RATE, PersistentDataType.INTEGER, rate)
    }

    /**
     * 向资源包暴露红石钟外观状态（属性按可能取值数降序排序，故 phase 在 clock 前）：
     * - `phase=0..19`：表盘当前帧，与真实红石周期同步（见 [currentDialFrame]）；
     * - `clock=on|disabled`：disabled 表示被外部红石信号禁用（静态停走贴图）。
     */
    override fun getBlockTextureProperties(): MutableMap<String, Pair<String, Int>> {
        val properties = super.getBlockTextureProperties()
        properties[PHASE_TEXTURE_PROPERTY] = lastDialFrame.toString() to CLOCK_DIAL_FRAMES
        val clock = if (mode == MODE_DISABLED) CLOCK_TEXTURE_DISABLED else CLOCK_TEXTURE_ON
        properties[CLOCK_TEXTURE_PROPERTY] = clock to CLOCK_TEXTURE_VARIANTS
        return properties
    }

    override fun tick() {
        val now = block.world.gameTime
        val input = block.maxReceivedPower() > 0

        // 对应原版 onNeighborBlockChange：
        // meta 2 且 p 变为 false → meta 0，并在一个完整周期后重新计划一次脉冲；
        // meta 0 且 p 为 true → meta 2（不取消已有计划刻；此时输出本就为 0）。
        if (mode == MODE_DISABLED && !input) {
            mode = MODE_IDLE
            refreshBlockTextureItem()
            scheduleIn(now, RedstoneClockConfig.periodTicks(rate))
        }
        if (mode == MODE_IDLE && input) {
            mode = MODE_DISABLED
            refreshBlockTextureItem()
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
                        scheduleIn(now, RedstoneClockConfig.gapTicks(rate))
                    }
                }

                MODE_IDLE -> {
                    // meta 0 → 1：输出 15 级脉冲，1 游戏刻后关断。
                    mode = MODE_PULSE
                    block.setTargetPower(TARGET_MAX_POWER)
                    scheduleIn(now, PULSE_DURATION)
                }

                // MODE_DISABLED：原版 updateTick 对 meta 2 没有任何分支，丢弃本次计划刻即可。
                else -> Unit
            }
        }

        // ExU2 表盘同步：每个游戏刻按脉冲时刻表折算当前表盘帧（见 [currentDialFrame]）。
        // 禁用期间表盘冻结（资源包已切换到静态 off 贴图），不更新 phase，避免无谓的刷新。
        if (mode != MODE_DISABLED) {
            val frame = currentDialFrame(now)
            if (frame != lastDialFrame) {
                lastDialFrame = frame
                refreshBlockTextureItem()
            }
        }
    }

    /**
     * 交互（参考 Utilitarian 红石钟）：
     * - 空手右键：调整频率（+1，潜行 +10），超限回到最小频率，动作栏提示当前频率；
     * - 左键点击：动作栏提示当前频率，不拦截正常挖掘；
     * - 主手持有物品时右键完全不处理，交给原版放置 / 使用流程。
     */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        // 仅处理主手，避免副手事件重复触发。
        if (event.hand != EquipmentSlot.HAND) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        if (event.action == Action.LEFT_CLICK_BLOCK) {
            player.sendActionBar(rateMessage(player))
            return
        }
        if (!event.action.isRightClick) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val held = event.item
        if (held != null && !held.isEmpty && !held.type.isAir) return

        event.setUseInteractedBlock(Event.Result.DENY)
        val step = if (player.isSneaking) RedstoneClockConfig.SNEAK_STEP else RedstoneClockConfig.STEP
        adjustRate(step)
        player.sendActionBar(rateMessage(player))
        player.swingHand(EquipmentSlot.HAND)
    }

    /**
     * 调整频率并立即更正已排定的计划刻。
     *
     * 规则与 Utilitarian 一致：每次加 [step]，超出 `[最小频率, 100]` 时回到最小频率；
     * 空闲时把下一次脉冲按新旧间隔差值平移（相当于原版 tickCounter 继续累加：
     * 新阈值若已被超过则下一 tick 立即触发）；被外部信号禁用时按周期差值平移。
     */
    internal fun adjustRate(step: Int) {
        val minRate = RedstoneClockConfig.minRate
        val candidate = rate + step
        val next = if (candidate < minRate || candidate > RedstoneClockConfig.MAX_RATE) minRate else candidate
        setRate(next)
    }

    private fun setRate(newRate: Int) {
        val clamped = RedstoneClockConfig.clampRate(newRate)
        if (clamped == rate) return
        val old = rate
        rate = clamped
        refreshBlockTextureItem()
        if (nextTickAt < 0) return
        val delta = when (mode) {
            MODE_IDLE -> RedstoneClockConfig.gapTicks(clamped) - RedstoneClockConfig.gapTicks(old)
            MODE_DISABLED -> RedstoneClockConfig.periodTicks(clamped) - RedstoneClockConfig.periodTicks(old)
            // 脉冲输出中：本次脉冲仍按 1 游戏刻正常关断，不改变关断时刻。
            else -> return
        }
        // 已超时的计划刻保持"立即到期"（下一 tick 消费），不要推回到过去或未来。
        nextTickAt = maxOf(block.world.gameTime, nextTickAt + delta)
    }

    /**
     * 折算当前表盘帧（0–19），等价于 ExU2 `TextureRedstoneClock` 的
     * `t = (worldTotalTime * 帧数 / 周期) % 帧数`：ExU2 周期固定 20 tick，表盘每
     * 游戏刻前进一帧、一个红石周期匀速转满一圈，帧 0 恰在脉冲开始时刻。
     *
     * 本实现把同样的匀速旋转锚定到自己的脉冲时刻表（而非绝对世界时间），使指针
     * 与该方块的真实输出同步：
     * - 脉冲输出中：周期起点就是本次脉冲时刻（nextTickAt = 脉冲时刻 + PULSE_DURATION）；
     * - 空闲：下一次脉冲在 nextTickAt，因此周期起点（上次脉冲）= nextTickAt - 周期。
     *
     * 调整频率只平移 nextTickAt（见 [setRate]），相位按新周期重新折算、不重置；
     * 禁用期间不调用本方法（表盘冻结）。
     */
    private fun currentDialFrame(now: Long): Int {
        val period = RedstoneClockConfig.periodTicks(rate)
        if (period <= 0 || nextTickAt < 0) return lastDialFrame
        val cycleStart = when (mode) {
            MODE_PULSE -> nextTickAt - PULSE_DURATION
            else -> nextTickAt - period
        }
        val elapsed = (now - cycleStart).mod(period)
        // elapsed ∈ [0, period)：等比映射到 20 帧（周期不足 20 tick 时只会用到部分帧）。
        return ((elapsed * CLOCK_DIAL_FRAMES) / period).toInt()
    }

    private fun rateMessage(player: Player): Component =
        GlobalTranslator.render(
            Component.translatable(MESSAGE_PREFIX + "rate", RebarArgument.of("rate", rate)),
            player.locale(),
        )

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

        /** meta 0 → 1 后计划 1 游戏刻关断：脉冲持续 1 游戏刻（与频率无关）。 */
        const val PULSE_DURATION = 1L

        /** 表盘相位属性名（custom_model_data nested select index 1：20 个取值）。 */
        const val PHASE_TEXTURE_PROPERTY = "phase"

        /** [PHASE_TEXTURE_PROPERTY] 的可能取值数（ExU2 表盘贴图 20 帧）。 */
        const val CLOCK_DIAL_FRAMES = 20

        /** 运行状态属性名（custom_model_data nested select index 2）。 */
        const val CLOCK_TEXTURE_PROPERTY = "clock"

        /** [CLOCK_TEXTURE_PROPERTY] 的运行状态值。 */
        const val CLOCK_TEXTURE_ON = "on"

        /** [CLOCK_TEXTURE_PROPERTY] 的禁用状态值。 */
        const val CLOCK_TEXTURE_DISABLED = "disabled"

        /** [CLOCK_TEXTURE_PROPERTY] 的可能取值数（on + disabled）。 */
        const val CLOCK_TEXTURE_VARIANTS = 2

        private const val MESSAGE_PREFIX = "verymanyutilities.message.redstone_clock."
    }
}

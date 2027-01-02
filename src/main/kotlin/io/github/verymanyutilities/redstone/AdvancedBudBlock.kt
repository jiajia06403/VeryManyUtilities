package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.VmuKeys
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 方块更新检测器(高级)（移植 ExU `TileEntityBUD` 的轮询检测，并叠加事件驱动即时响应）。
 *
 * 在普通 BUD 的基础上：
 * - 事件驱动 + 轮询双通道：相邻方块变化事件或本方块自身收到方块更新时立即响应（与普通 BUD 同一 tick，无 1 tick 延迟），
 *   同时每 tick 轮询六个邻居的「指纹」（方块类型 + `blockData.asString` + 方块实体数据，
 *   见 [appendBlockEntityState]；Rebar 方块额外检查虚拟库存与物流槽位，见 [appendRebarContainerState]），
 *   因此也能检测物品栏 / 熔炉进度 / 告示牌文字以及 Rebar 容器物品槽等数据变化；
 * - Rebar 流体容器（[io.github.pylonmc.rebar.block.interfaces.FluidTankRebarBlock] /
 *   [io.github.pylonmc.rebar.block.interfaces.FluidBufferRebarBlock]）不参与指纹比较：
 *   仅在液量从「未满」变为「已满」时触发一次脉冲（已满期间不持续输出）；
 * - 首次 tick（放置 / 区块加载后）只建立基线，不触发（对应原版 `init` 标志）；
 * - 邻居是 BUD 类方块（普通 / 高级）时整项跳过（对应原版 `id != getBlockType()`）；
 * - 脉冲 / 重触发 / 冷却补发状态机与普通 BUD 完全一致，共用 `bud.yml` 与 `BUD_MODE` / `BUD_STATE_UNTIL` 两个 PDC key；
 * - 每次自身输出变化后立即重采样邻居指纹，避免把自己的红石输出（如相邻红石线 `power` 变化）
 *   误判成邻居变化而自激振荡。
 */
class AdvancedBudBlock : RebarBlock, TickingRebarBlock {

    /** 0 空闲 / 1 脉冲输出中 / 2 冷却中。 */
    internal var mode: Int = BUD_MODE_IDLE

    /** 当前状态结束的 `world.gameTime`。 */
    internal var stateUntil: Long = 0L

    /** 冷却期间收到过更新：冷却结束后立即补发脉冲（不持久化，随加载重置）。 */
    private var pendingTrigger: Boolean = false

    /** 正在写自身输出：忽略这次写入同步引发的邻居变化事件与指纹差异，避免自触发循环。 */
    private var writingOutput: Boolean = false

    /** 六个方向上一次采样的指纹；null 表示尚未记录（首次 tick 建立基线）。 */
    private val fingerprints = arrayOfNulls<String>(SIX_FACES.size)

    /** 六个方向的邻居上次是否已装满流体（用于只在「未满 → 已满」的边沿触发一次）。 */
    private val fluidFull = BooleanArray(SIX_FACES.size)

    /**
     * 本轮已由事件通道触发过的邻居方向：事件可能先于方块实际变化触发，
     * 下一轮轮询若发现该方向指纹变化，只更新基线、不重复触发（每次轮询后清空）。
     */
    private val handledByEvent = BooleanArray(SIX_FACES.size)

    /** 是否已完成首轮基线采样（不持久化：每次加载后的首 tick 都重新建立基线，同原版）。 */
    private var initialized = false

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
        // 与普通 BUD 相同的加载恢复：保证物理标靶 power 与逻辑状态一致。
        val now = block.world.gameTime
        val settings = BudConfig.settings
        when (mode) {
            BUD_MODE_PULSE -> {
                if (now >= stateUntil) {
                    block.setTargetPower(0)
                    enterAfterPulse(now, settings)
                } else {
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
        val settings = BudConfig.settings

        // 1. 先推进脉冲 / 冷却状态机（与普通 BUD 完全一致）。
        when (mode) {
            BUD_MODE_PULSE -> if (now >= stateUntil) {
                writePower(0)
                enterAfterPulse(now, settings)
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

        // 2. 轮询六个邻居并更新指纹（兜底：捕捉没有对应 Bukkit 事件的状态 / 方块实体数据变化）。
        var changed = false
        for (i in SIX_FACES.indices) {
            val neighbor = block.getRelative(SIX_FACES[i])
            if (!neighbor.isChunkLoaded) continue
            val rebar = rebarBlockAt(neighbor)
            // 原版 checkDir：邻居是同类方块（普通 / 高级 BUD）时整段跳过，不更新记录也不触发。
            if (isBudType(rebar)) {
                fluidFull[i] = false
                continue
            }

            val fullNow = isRebarFluidContainerFull(rebar)
            val fullBefore = fluidFull[i]
            fluidFull[i] = fullNow

            val current = fingerprint(neighbor, rebar)
            if (!initialized) {
                // 首轮只建立基线，不比较、不触发。
                fingerprints[i] = current
                continue
            }
            if (current != fingerprints[i]) {
                fingerprints[i] = current
                if (handledByEvent[i]) {
                    // 事件早于方块实际变化触发时，这里的差异就是同一次变化：只更新基线，不重复触发。
                    handledByEvent[i] = false
                } else {
                    changed = true
                }
            }
            // 流体容器：只有在液量从「未满」变成「已满」时才触发一次（已满状态持续时不重复触发）。
            if (fullNow && !fullBefore) changed = true
        }

        // 事件通道的差异吸收只覆盖紧接着的一轮轮询：事件若是无实际变化的物理检查，不影响后续检测。
        handledByEvent.fill(false)

        if (!initialized) {
            initialized = true
            return
        }

        if (changed) requestTrigger()
    }

    /**
     * 相邻方块变化事件到达时的即时通道（由 [RedstoneListener] 的 [notifyChanged] 调用）：
     * 收到事件立即触发，不等待下 tick 轮询。
     *
     * 与普通 BUD 一致，脉冲中刷新时长、冷却中记为待触发；自身输出同步引发的物理事件由
     * [writingOutput] 屏蔽，不会自触发。首轮基线建立前不响应（同 [tick] 的 init 语义）。
     *
     * @param direction 从本方块指向被改变邻居的方向，用于标记该方向本轮由事件通道处理。
     */
    internal fun onNeighborChanged(direction: BlockFace) {
        if (!initialized || writingOutput) return
        markHandledByEvent(direction)
        requestTrigger()
    }

    /**
     * 本方块这一格本身收到方块更新时的即时通道（由 [RedstoneListener] 的 `BlockPhysicsEvent` 处理调用）。
     *
     * 与 [onNeighborChanged] 行为一致；[source] 是引发更新的方块，相邻时可据此确定方向并吸收
     * 紧随其后的轮询差异；不相邻（或无法确定方向）时同样触发，只是不做方向标记。
     */
    internal fun onBlockUpdated(source: Block?) {
        if (!initialized || writingOutput) return
        source?.let { block.getFace(it) }?.let { markHandledByEvent(it) }
        requestTrigger()
    }

    private fun markHandledByEvent(direction: BlockFace) {
        val index = SIX_FACES.indexOf(direction)
        if (index >= 0) handledByEvent[index] = true
    }

    /**
     * 统一的触发入口（事件 / 轮询 / 冷却补发共用）：
     * - 空闲：立即开始脉冲；
     * - 脉冲中：刷新脉冲时长，输出继续保持 15；
     * - 冷却中：记为待触发，冷却结束立即补发。
     */
    private fun requestTrigger() {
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

    private fun enterAfterPulse(now: Long, settings: BudConfig.Settings) {
        if (settings.cooldownTicks > 0L) {
            mode = BUD_MODE_COOLDOWN
            stateUntil = now + settings.cooldownTicks
        } else {
            mode = BUD_MODE_IDLE
            stateUntil = 0L
        }
    }

    /**
     * 写自身红石输出；写完后立刻重采样邻居指纹。
     *
     * 自身输出会同步改变相邻红石线 / 中继器等的 `blockData`，若不重采样会被下一 tick 的轮询
     * （或事件通道）当成邻居变化再次触发，形成自激振荡。
     */
    private fun writePower(power: Int) {
        writingOutput = true
        try {
            block.setTargetPower(power)
        } finally {
            writingOutput = false
        }
        refreshBaselines()
    }

    /** 把六个可跟踪邻居的当前指纹（及流体容器是否已满）直接记为基线（不触发）。 */
    private fun refreshBaselines() {
        if (!initialized) return
        for (i in SIX_FACES.indices) {
            val neighbor = block.getRelative(SIX_FACES[i])
            if (!neighbor.isChunkLoaded) continue
            val rebar = rebarBlockAt(neighbor)
            if (isBudType(rebar)) {
                fluidFull[i] = false
                continue
            }
            fingerprints[i] = fingerprint(neighbor, rebar)
            fluidFull[i] = isRebarFluidContainerFull(rebar)
        }
    }

    /**
     * 计算单个邻居的指纹：方块类型 + 方块状态字符串 + 方块实体数据 + Rebar 容器（虚拟库存 / 物流槽位）。
     */
    private fun fingerprint(target: Block, rebar: RebarBlock?): String {
        val sb = StringBuilder(96)
        sb.append(target.type.name).append('|').append(target.blockData.asString)
        if (!target.type.isAir) {
            // Paper 的 getState(false) 为非快照读取，直接读取当前方块实体数据；每次读取有少量开销，
            // 但高级 BUD 每 tick 只对 6 个邻居各读一次，可以接受。
            appendBlockEntityState(sb, target.getState(false))
        }
        if (rebar != null) {
            appendRebarContainerState(sb, rebar)
        }
        return sb.toString()
    }
}

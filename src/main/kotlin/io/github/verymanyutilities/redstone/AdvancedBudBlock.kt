package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.VmuKeys
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 方块更新检测器(高级)（移植 ExU `TileEntityBUD` 的轮询检测）。
 *
 * 与普通 BUD 的区别：
 * - 不依赖方块变化事件，而是每 tick 主动轮询六个邻居的「指纹」
 *   （方块类型 + `blockData.asString` + 方块实体数据，见 [appendBlockEntityState]），
 *   因此也能检测物品栏 / 熔炉进度 / 唱片机 / 讲台页码等方块实体数据变化，以及原版 metadata 变化；
 * - 首次 tick（放置 / 区块加载后）只建立基线，不触发（对应原版 `init` 标志）；
 * - 邻居是 BUD 类方块（普通 / 高级）时整项跳过（对应原版 `id != getBlockType()`）；
 * - 脉冲 / 冷却状态机与普通 BUD 完全一致，共用 `bud.yml` 与 `BUD_MODE` / `BUD_STATE_UNTIL` 两个 PDC key；
 *   冷却期间邻居变化只更新指纹、不补触发（同原版）。
 */
class AdvancedBudBlock : RebarBlock, TickingRebarBlock {

    /** 0 空闲 / 1 脉冲输出中 / 2 冷却中。 */
    internal var mode: Int = BUD_MODE_IDLE

    /** 当前状态结束的 `world.gameTime`。 */
    internal var stateUntil: Long = 0L

    /** 六个方向上一次采样的指纹；null 表示尚未记录（首次 tick 建立基线）。 */
    private val fingerprints = arrayOfNulls<String>(SIX_FACES.size)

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
        when (mode) {
            BUD_MODE_PULSE -> {
                if (now >= stateUntil) {
                    block.setTargetPower(0)
                    mode = BUD_MODE_COOLDOWN
                    stateUntil = now + BudConfig.settings.cooldownTicks
                } else {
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
        val settings = BudConfig.settings

        // 1. 先推进脉冲 / 冷却状态机（与普通 BUD 完全一致）。
        when (mode) {
            BUD_MODE_PULSE -> if (now >= stateUntil) {
                block.setTargetPower(0)
                mode = BUD_MODE_COOLDOWN
                stateUntil = now + settings.cooldownTicks
            }

            BUD_MODE_COOLDOWN -> if (now >= stateUntil) {
                mode = BUD_MODE_IDLE
            }
        }

        // 2. 轮询六个邻居并更新指纹。
        var changed = false
        for (i in SIX_FACES.indices) {
            val neighbor = block.getRelative(SIX_FACES[i])
            if (!neighbor.isChunkLoaded) continue
            // 原版 checkDir：邻居是同类方块（普通 / 高级 BUD）时整段跳过，不更新记录也不触发。
            if (isBudType(rebarBlockAt(neighbor))) continue

            val current = fingerprint(neighbor)
            if (!initialized) {
                // 首轮只建立基线，不比较、不触发。
                fingerprints[i] = current
                continue
            }
            if (current != fingerprints[i]) {
                fingerprints[i] = current
                changed = true
            }
        }

        if (!initialized) {
            initialized = true
            return
        }

        // 冷却 / 脉冲期间只更新指纹，不补触发。
        if (changed && mode == BUD_MODE_IDLE) {
            mode = BUD_MODE_PULSE
            stateUntil = now + settings.pulseTicks
            block.setTargetPower(TARGET_MAX_POWER)
        }
    }

    /** 计算单个邻居的指纹：方块类型 + 方块状态字符串 + 方块实体数据。 */
    private fun fingerprint(target: Block): String {
        val sb = StringBuilder(96)
        sb.append(target.type.name).append('|').append(target.blockData.asString)
        if (!target.type.isAir) {
            // Paper 的 getState(false) 为非快照读取，直接读取当前方块实体数据；每次读取有少量开销，
            // 但高级 BUD 每 tick 只对 6 个邻居各读一次，可以接受。
            appendBlockEntityState(sb, target.getState(false))
        }
        return sb.toString()
    }
}

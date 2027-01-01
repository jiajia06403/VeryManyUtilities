package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.scanner.ScannerBlock
import io.github.verymanyutilities.tpsmeter.TpsMeterBlock
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.AnaloguePowerable

/** 六个正交方向（不含 `BlockFace.SELF`）。 */
internal val SIX_FACES: List<BlockFace> = listOf(
    BlockFace.UP,
    BlockFace.DOWN,
    BlockFace.NORTH,
    BlockFace.SOUTH,
    BlockFace.EAST,
    BlockFace.WEST,
)

/** 标靶方块 `power` 的最大值（15 级脉冲）。 */
internal const val TARGET_MAX_POWER = 15

/**
 * 把标靶方块（`Material.TARGET`，`AnaloguePowerable`）的物理 `power` 设为 [power]。
 *
 * 三个红石方块全部借用原版标靶作为物理载体：26.3 中 `BlockBehaviour.getSignal` 默认与方向无关、
 * 直接返回 `ownSignal`（标靶为 `OUTPUT_POWER`），且不会被邻居更新 / 随机刻重置，
 * 因此 `power > 0` 时对六个方向都发射对应等级的弱充能。
 *
 * 通过 `block.blockData = data` 写回（`applyPhysics = true`），保持红石网络 / 邻块同步更新；
 * 值未变化时不写，避免无意义的物理更新与事件风暴。
 */
internal fun Block.setTargetPower(power: Int) {
    val data = blockData as? AnaloguePowerable ?: return
    if (data.power == power) return
    data.power = power
    blockData = data
}

/**
 * 读取六个方向邻居提供给本方块的最大红石信号（对应原版 `hasNeighborSignal` / `getBestNeighborSignal`）。
 *
 * Bukkit 的 [Block.getBlockPower] 参数语义是「从该面流入本方块的信号」，所以查询某个邻居的供能必须
 * 在**邻居**身上查询朝向本方块的那一面：`neighbor.getBlockPower(face.oppositeFace)`。
 * 直接对本方块调用 `getBlockPower(face)` 只会看到红石线 / 间接充能，读不到相邻的红石块、红石火把、
 * 中继器、比较器等强信号源（实测 26.3 如此）。
 */
internal fun Block.maxReceivedPower(): Int {
    var max = 0
    for (face in SIX_FACES) {
        val power = getRelative(face).getBlockPower(face.oppositeFace)
        if (power > max) {
            max = power
            if (max >= TARGET_MAX_POWER) break
        }
    }
    return max
}

/** 当前区块已加载时读取 Rebar 方块；区块未加载直接返回 null（避免 `BlockStorage.get` 抛异常）。 */
internal fun rebarBlockAt(block: Block): RebarBlock? {
    if (!block.isChunkLoaded) return null
    return BlockStorage.get(block)
}

/** 普通 / 高级 BUD 类方块（原版两类共用 `BlockBUD`，对应 `par5 != this` / `id != getBlockType()`）。 */
internal fun isBudType(block: RebarBlock?): Boolean = block is BudBlock || block is AdvancedBudBlock

/** 借用标靶作为物理载体的方块（用于 [io.papermc.paper.event.block.TargetHitEvent] 拦截）。 */
internal fun isRedstoneTargetBlock(block: RebarBlock?): Boolean =
    block is BudBlock || block is AdvancedBudBlock || block is RedstoneClockBlock ||
        block is TpsMeterBlock || block is ScannerBlock

package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.FluidRebarBlock
import io.github.pylonmc.rebar.fluid.FluidPointType
import io.github.pylonmc.rebar.fluid.RebarFluid
import io.github.pylonmc.rebar.util.IMMEDIATE_FACES
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 垃圾桶(流体)（复古 ExU Trash Can (Fluid)）：
 * - 实现 [FluidRebarBlock]，六个面各创建一个 `INPUT` 流体点，
 *   可接入 Pylon 流体管道；任何流入的流体都立即销毁，无容量上限。
 * - 没有右键交互（原版 ExU 流体垃圾桶同样不能用桶右键倒入）。
 */
class TrashCanFluidBlock : RebarBlock, FluidRebarBlock {

    /** 创造构造函数：在放置时创建六面流体输入点。 */
    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        for (face in IMMEDIATE_FACES) {
            createFluidPoint(FluidPointType.INPUT, face)
        }
    }

    /** 加载构造函数：流体点实体由 EntityHolderRebarBlock 的持久化数据恢复。 */
    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    /** 请求任意流体且不设上限，使管道在单次流体 tick 内尽可能多地把流体送进来。 */
    override fun fluidAmountRequested(fluid: RebarFluid): Double = Double.MAX_VALUE

    /** 流入即销毁。 */
    override fun onFluidAdded(fluid: RebarFluid, amount: Double) {
        // 直接丢弃。
    }
}

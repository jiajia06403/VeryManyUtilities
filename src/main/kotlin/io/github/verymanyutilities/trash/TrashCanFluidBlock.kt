package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.FluidRebarBlock
import io.github.pylonmc.rebar.fluid.FluidPointType
import io.github.pylonmc.rebar.fluid.RebarFluid
import io.github.pylonmc.rebar.util.IMMEDIATE_FACES
import io.github.verymanyutilities.util.ResourcePackFallbackHolder
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 垃圾桶(流体)（复古 ExU Trash Can (Fluid)）：
 * - 实现 [FluidRebarBlock]，六个面各创建一个 `INPUT` 流体点，
 *   可接入 Pylon 流体管道；任何流入的流体都立即销毁，无容量上限。
 * - 没有右键交互（原版 ExU 流体垃圾桶同样不能用桶右键倒入）。
 *
 * 外观：与 [TrashCanBlock] 一致——屏障载体 + 资源包立体桶形模型（贴图玩家）/
 * [TrashCanDisplays] 原版材质回退展示实体（其余玩家），桶盖为青色混凝土以示区分。
 */
class TrashCanFluidBlock : RebarBlock, FluidRebarBlock, ResourcePackFallbackHolder {

    /** 创造构造函数：在放置时创建六面流体输入点。 */
    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        for (face in IMMEDIATE_FACES) {
            createFluidPoint(FluidPointType.INPUT, face)
        }
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
    }

    /** 加载构造函数：流体点实体由 EntityHolderRebarBlock 的持久化数据恢复。 */
    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        super.postLoad()
        // 旧版本垃圾桶的物理载体是青色混凝土，先归一化为屏障，再补齐回退展示实体并切换可见性。
        TrashCanDisplays.normalizeCarrier(this)
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
        applyFallbackVisibility()
    }

    override fun fallbackDisplayEntities() = TrashCanDisplays.fallbackDisplays(this)

    companion object {
        /** 回退展示实体桶盖材质（流体垃圾桶：青色混凝土，与物品的 item_model 回退材质一致）。 */
        val FALLBACK_LID_MATERIAL: Material = Material.CYAN_CONCRETE
    }

    /** 请求任意流体且不设上限，使管道在单次流体 tick 内尽可能多地把流体送进来。 */
    override fun fluidAmountRequested(fluid: RebarFluid): Double = Double.MAX_VALUE

    /** 流入即销毁。 */
    override fun onFluidAdded(fluid: RebarFluid, amount: Double) {
        // 直接丢弃。
    }
}

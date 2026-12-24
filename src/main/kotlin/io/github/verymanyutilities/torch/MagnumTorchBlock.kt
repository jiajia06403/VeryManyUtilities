package io.github.verymanyutilities.torch

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.BlockDisplay
import org.bukkit.persistence.PersistentDataContainer

/**
 * 卓越火炬（Magnum Torch，复古 ExU）方块。
 *
 * 本体是不可见的 [Material.BARRIER] 完整方块（只能放在方块上方），
 * 可见模型由持久化的单个 [BlockDisplay] 呈现：使用普通火把的方块数据，
 * 通过非等比缩放与平移形变为更大的立式火炬（柄底与方块底面齐平，亮度 15），
 * 无需客户端资源包；禁刷逻辑与区块索引由 [MagnumTorchManager] 统一处理。
 */
class MagnumTorchBlock : RebarBlock, EntityHolderRebarBlock {

    /** 视觉完全由展示实体实现，不需要 Rebar 的默认方块贴图实体。 */
    override var disableBlockTextureEntity = true

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        spawnDisplay()
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        if (getHeldEntityUuid(TORCH_DISPLAY) == null) {
            spawnDisplay()
            return
        }
        // 兼容旧版本已放置的火炬：展示实体会持久化旧变换矩阵，加载时重新应用以修正偏移。
        getHeldEntity(BlockDisplay::class.java, TORCH_DISPLAY)?.let(::applyTransform)
    }

    private fun buildTransform(): TransformBuilder = TransformBuilder()
        // Rebar 的 buildForBlockDisplay() 会在末尾追加 T(-0.5)，缩放/平移均以方块中心为原点。
        // 柄底 y=0 缩放后位于方块中心下方 0.5*SCALE_VERTICAL 处，需上移 BASE_OFFSET
        // 使其回到方块底面（中心下方 0.5 格）。
        .translate(0.0, BASE_OFFSET, 0.0)
        .scale(SCALE_HORIZONTAL, SCALE_VERTICAL, SCALE_HORIZONTAL)

    private fun applyTransform(display: BlockDisplay) {
        display.setTransformationMatrix(buildTransform().buildForBlockDisplay())
    }

    private fun spawnDisplay() {
        if (!isChunkLoaded) return
        val display = BlockDisplayBuilder()
            .blockData(Material.TORCH.createBlockData())
            .transformation(buildTransform())
            .brightness(15)
            .viewRange(VIEW_RANGE)
            .persistent(true)
            .build(block.location.toCenterLocation())

        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)
        addEntity(TORCH_DISPLAY, display)
    }

    companion object {
        private const val TORCH_DISPLAY = "torch_display"
        private const val VIEW_RANGE = 1.0f

        /** 横向放大倍率：原版火把柄宽 2 像素 → 4 像素（比普通火把宽 1 倍）。 */
        private const val SCALE_HORIZONTAL = 2.0

        /** 纵向放大倍率：比普通火把高 1.4 倍（1.3~1.5 倍区间）。 */
        private const val SCALE_VERTICAL = 1.4

        /** 形变后柄底与方块底面对齐所需的竖直偏移（格）：0.5*SCALE_VERTICAL - 0.5 = 0.2。 */
        private const val BASE_OFFSET = 0.5 * (SCALE_VERTICAL - 1.0)
    }
}

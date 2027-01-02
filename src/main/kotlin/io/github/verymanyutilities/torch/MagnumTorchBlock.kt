package io.github.verymanyutilities.torch

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import io.github.verymanyutilities.util.ResourcePackFallbackHolder
import io.github.verymanyutilities.util.ResourcePackFallbacks
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.persistence.PersistentDataContainer

/**
 * 卓越火炬（Magnum Torch，复古 ExU）方块。
 *
 * 本体是不可见的 [Material.BARRIER] 完整方块（玩家放置时只能放在方块正上方；生存模式下由
 * [MagnumTorchManager.onBlockDamage] 放行瞬间破坏，掉落走 Rebar 默认流程）。
 * 可见外观分两套，按玩家是否使用资源包二选一（互斥由 [ResourcePackFallbackHolder] 保证）：
 * - **资源包模型**（Rebar 方块贴图实体）：满格高、上下等宽的立式火炬（与 ExU 原版一致），贴图与物品图标一致；
 * - **回退展示实体**（[EntityHolderRebarBlock] 持久化的 BlockDisplay）：原版火把方块数据
 *   非等比放大（柄宽 4px、总高 1 格），供未安装 / 未启用资源包的玩家观看。
 *
 * 亮度 15；禁刷逻辑与区块索引由 [MagnumTorchManager] 统一处理。
 */
class MagnumTorchBlock : RebarBlock, EntityHolderRebarBlock, ResourcePackFallbackHolder {

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        syncDisplay()
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        // 区块重载：补齐缺失的展示实体、修正旧版本展示实体的形变，并按玩家设置切换可见性。
        syncDisplay()
        applyFallbackVisibility()
    }

    /** 补齐展示实体；已存在时重新应用变换（修正旧版本遗留的错误缩放 / 偏移）。 */
    private fun syncDisplay() {
        if (!isChunkLoaded) return
        val existing = getHeldEntity(BlockDisplay::class.java, TORCH_DISPLAY)
        if (existing != null) {
            applyTransform(existing)
            ResourcePackFallbacks.applyVisibility(existing)
            return
        }
        spawnDisplay(block.location.toCenterLocation())
    }

    private fun applyTransform(display: BlockDisplay) {
        display.setTransformationMatrix(buildTransform().buildForBlockDisplay())
    }

    private fun spawnDisplay(center: Location) {
        val display = BlockDisplayBuilder()
            .blockData(Material.TORCH.createBlockData())
            .transformation(buildTransform())
            .brightness(15)
            .viewRange(VIEW_RANGE)
            .persistent(true)
            .build(center)

        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)
        addEntity(TORCH_DISPLAY, display)
        ResourcePackFallbacks.applyVisibility(display)
    }

    override fun fallbackDisplayEntities(): List<Display> =
        listOfNotNull(getHeldEntity(Display::class.java, TORCH_DISPLAY))

    /**
     * 回退火炬的形变：
     * - 原版火把方块模型高 10px = 0.625 格；纵向放大 [SCALE_VERTICAL] 倍后总高恰为 1 格，
     *   与资源包模型一致；
     * - 横向放大 [SCALE_HORIZONTAL] 倍：柄宽 2px → 4px，与资源包模型同宽；
     * - Rebar 的 buildForBlockDisplay() 会在末尾追加 T(-0.5)，缩放/平移均以方块中心为原点，
     *   因此需要 [BASE_OFFSET] 把柄底从「中心下方 0.3125×SCALE_VERTICAL」上移回方块底面。
     */
    private fun buildTransform(): TransformBuilder = TransformBuilder()
        .translate(0.0, BASE_OFFSET, 0.0)
        .scale(SCALE_HORIZONTAL, SCALE_VERTICAL, SCALE_HORIZONTAL)

    companion object {
        private const val TORCH_DISPLAY = "torch_display"
        private const val VIEW_RANGE = 1.0f

        /** 原版火把方块模型的高度（格）。 */
        private const val VANILLA_TORCH_HEIGHT = 0.625

        /** 回退火炬总高（格），与资源包模型一致：1（满格）。 */
        private const val TORCH_TOTAL_HEIGHT = 1.0

        /** 横向放大倍率：原版火把柄宽 2px → 4px（与资源包模型上下等宽一致）。 */
        private const val SCALE_HORIZONTAL = 2.0

        /** 纵向放大倍率：0.625 → 1 格。 */
        private const val SCALE_VERTICAL = TORCH_TOTAL_HEIGHT / VANILLA_TORCH_HEIGHT

        /** 形变后柄底与方块底面对齐所需的竖直偏移（格）：0.3125×SCALE_VERTICAL - 0.5。 */
        private const val BASE_OFFSET = 0.5 * VANILLA_TORCH_HEIGHT * SCALE_VERTICAL - 0.5
    }
}

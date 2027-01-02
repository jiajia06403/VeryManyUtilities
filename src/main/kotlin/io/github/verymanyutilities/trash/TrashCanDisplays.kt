package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.util.ResourcePackFallbacks
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.data.BlockData
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display

/**
 * 垃圾桶的「无资源包回退外观」：与 ExU2 原版三段造型一致——桶身（12×10×12 px）
 * + 桶沿（14×4×14 px，每侧外扩 1px）+ 顶部提手（6×2×2 px）。
 *
 * 形状与资源包模型一致，三种变体以桶沿颜色区分
 * （普通 = 铁块、流体 = 青色混凝土、能量 = 红石块，与物品的 `item_model` 回退材质相同）；
 * 桶身固定铁块、提手固定灰色混凝土。
 * 使用资源包自定义方块贴图的玩家看不到这些展示实体（由 [ResourcePackFallbacks] 隐藏），
 * 改为看到贴图模型；其余玩家看到这里的原版材质造型。
 */
internal object TrashCanDisplays {

    /** 桶身展示实体在 [EntityHolderRebarBlock] 中的名字。 */
    const val BODY_ENTITY = "fallback_body"

    /** 桶沿展示实体在 [EntityHolderRebarBlock] 中的名字。 */
    const val LID_ENTITY = "fallback_lid"

    /** 提手展示实体在 [EntityHolderRebarBlock] 中的名字。 */
    const val HANDLE_ENTITY = "fallback_handle"

    /** 桶身尺寸（px）：平面 12×12，y 0..10。 */
    private const val BODY_WIDTH_PX = 12.0
    private const val BODY_HEIGHT_PX = 10.0

    /** 桶沿尺寸（px）：平面 14×14，y 10..14。 */
    private const val LID_WIDTH_PX = 14.0
    private const val LID_HEIGHT_PX = 4.0
    private const val LID_BOTTOM_PX = 10.0

    /** 提手尺寸（px）：6×2×2，y 14..16，居中（x 5..11、z 7..9）。 */
    private const val HANDLE_WIDTH_PX = 6.0
    private const val HANDLE_HEIGHT_PX = 2.0
    private const val HANDLE_DEPTH_PX = 2.0
    private const val HANDLE_BOTTOM_PX = 14.0

    /** 补齐缺失的桶身 / 桶沿 / 提手展示实体；已存在时重新应用变换（修正旧数据）。 */
    fun ensureDisplays(block: EntityHolderRebarBlock, lidMaterial: Material) {
        if (!block.block.isChunkLoaded) return
        val center = block.block.location.toCenterLocation()
        ensureDisplay(
            block, BODY_ENTITY, center, Material.IRON_BLOCK.createBlockData(),
            boxTransform(BODY_WIDTH_PX, BODY_HEIGHT_PX, BODY_WIDTH_PX, 0.0),
        )
        ensureDisplay(
            block, LID_ENTITY, center, lidMaterial.createBlockData(),
            boxTransform(LID_WIDTH_PX, LID_HEIGHT_PX, LID_WIDTH_PX, LID_BOTTOM_PX),
        )
        ensureDisplay(
            block, HANDLE_ENTITY, center, Material.GRAY_CONCRETE.createBlockData(),
            boxTransform(HANDLE_WIDTH_PX, HANDLE_HEIGHT_PX, HANDLE_DEPTH_PX, HANDLE_BOTTOM_PX),
        )
    }

    /** 当前已加载的回退展示实体。 */
    fun fallbackDisplays(block: EntityHolderRebarBlock): List<Display> =
        listOfNotNull(
            block.getHeldEntity(Display::class.java, BODY_ENTITY),
            block.getHeldEntity(Display::class.java, LID_ENTITY),
            block.getHeldEntity(Display::class.java, HANDLE_ENTITY),
        )

    /**
     * 旧版本垃圾桶的物理载体是铁块 / 青色混凝土 / 红石块（0.2.0 起统一为屏障），
     * 加载旧数据时把物理方块归一化为屏障，避免回退展示实体与旧载体方块叠加。
     */
    fun normalizeCarrier(block: EntityHolderRebarBlock) {
        if (block.block.type != Material.BARRIER) {
            block.block.setType(Material.BARRIER, false)
        }
    }

    private fun ensureDisplay(
        block: EntityHolderRebarBlock,
        name: String,
        center: Location,
        data: BlockData,
        transform: TransformBuilder,
    ) {
        val existing = block.getHeldEntity(BlockDisplay::class.java, name)
        if (existing != null) {
            existing.setTransformationMatrix(transform.buildForBlockDisplay())
            ResourcePackFallbacks.applyVisibility(existing)
            return
        }
        val display = BlockDisplayBuilder()
            .blockData(data)
            .transformation(transform)
            .viewRange(VIEW_RANGE)
            .persistent(true)
            .build(center)
        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)
        block.addEntity(name, display)
        ResourcePackFallbacks.applyVisibility(display)
    }

    /**
     * 轴对齐盒子（水平居中）：底面位于方块 y = [bottomPx] px。
     *
     * TransformBuilder 的合成顺序为 T * S * T(-0.5)：模型先以方块中心为原点缩放再平移，
     * 因此盒体中心（block-space y = bottom + height/2）对应平移量 center/16 - 0.5。
     */
    private fun boxTransform(widthPx: Double, heightPx: Double, depthPx: Double, bottomPx: Double): TransformBuilder {
        val centerY = (bottomPx + heightPx / 2.0) / 16.0 - 0.5
        return TransformBuilder()
            .translate(0.0, centerY, 0.0)
            .scale(widthPx / 16.0, heightPx / 16.0, depthPx / 16.0)
    }

    private const val VIEW_RANGE = 1.0f
}

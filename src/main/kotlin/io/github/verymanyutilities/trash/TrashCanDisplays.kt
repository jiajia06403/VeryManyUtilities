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
 * 垃圾桶的「无资源包回退外观」：桶身（内缩 1.5px、高 12px 的铁块展示实体）
 * + 桶盖（16×4×16、覆盖方块顶部的变体材质展示实体）。
 *
 * 形状与资源包的立体桶形模型一致（桶身内缩 + 凸出桶盖），三种变体以桶盖颜色区分
 * （普通 = 铁块、流体 = 青色混凝土、能量 = 红石块，与物品的 `item_model` 回退材质相同）。
 * 使用资源包自定义方块贴图的玩家看不到这些展示实体（由 [ResourcePackFallbacks] 隐藏），
 * 改为看到贴图模型；其余玩家看到这里的原版材质造型。
 */
internal object TrashCanDisplays {

    /** 桶身展示实体在 [EntityHolderRebarBlock] 中的名字。 */
    const val BODY_ENTITY = "fallback_body"

    /** 桶盖展示实体在 [EntityHolderRebarBlock] 中的名字。 */
    const val LID_ENTITY = "fallback_lid"

    /** 桶身宽度（px）：与资源包模型一致，左右各内缩 1.5px。 */
    private const val BODY_WIDTH_PX = 13.0

    /** 桶身高度（px）：底部到 y=12。 */
    private const val BODY_HEIGHT_PX = 12.0

    /** 桶盖高度（px）：y=12 到方块顶面。 */
    private const val LID_HEIGHT_PX = 4.0

    /** 补齐缺失的桶身 / 桶盖展示实体；已存在时重新应用变换（修正旧数据）。 */
    fun ensureDisplays(block: EntityHolderRebarBlock, lidMaterial: Material) {
        if (!block.block.isChunkLoaded) return
        val center = block.block.location.toCenterLocation()
        ensureDisplay(block, BODY_ENTITY, center, Material.IRON_BLOCK.createBlockData(), bodyTransform())
        ensureDisplay(block, LID_ENTITY, center, lidMaterial.createBlockData(), lidTransform())
    }

    /** 当前已加载的回退展示实体。 */
    fun fallbackDisplays(block: EntityHolderRebarBlock): List<Display> =
        listOfNotNull(
            block.getHeldEntity(Display::class.java, BODY_ENTITY),
            block.getHeldEntity(Display::class.java, LID_ENTITY),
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
     * 桶身：[BODY_WIDTH_PX]×[BODY_HEIGHT_PX]×[BODY_WIDTH_PX] px，底面与方块底面齐平。
     *
     * TransformBuilder 的合成顺序为 T * S * T(-0.5)：模型先以方块中心为原点缩放再平移，
     * 因此桶身中心（block-space y = 6px = 0.375）对应平移量 0.375 - 0.5。
     */
    private fun bodyTransform(): TransformBuilder = TransformBuilder()
        .translate(0.0, (BODY_HEIGHT_PX / 2.0) / 16.0 - 0.5, 0.0)
        .scale(BODY_WIDTH_PX / 16.0, BODY_HEIGHT_PX / 16.0, BODY_WIDTH_PX / 16.0)

    /** 桶盖：16×[LID_HEIGHT_PX]×16 px，覆盖方块顶部（block-space y 12..16）。 */
    private fun lidTransform(): TransformBuilder = TransformBuilder()
        .translate(0.0, (16.0 - LID_HEIGHT_PX / 2.0) / 16.0 - 0.5, 0.0)
        .scale(1.0, LID_HEIGHT_PX / 16.0, 1.0)

    private const val VIEW_RANGE = 1.0f
}

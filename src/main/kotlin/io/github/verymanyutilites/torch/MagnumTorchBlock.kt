package io.github.verymanyutilites.torch

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.entity.BlockDisplay
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer

/**
 * 卓越火炬（Magnum Torch，复古 ExU）方块。
 *
 * 本体是不可见的 [Material.BARRIER] 完整方块（只能立在实心方块上方），
 * 可见模型由持久化的单个 [BlockDisplay] 呈现：使用灵魂火把的方块数据，
 * 通过非等比缩放与平移形变为更大的立式火炬（柄底与方块底面齐平，亮度 15），
 * 无需客户端资源包；禁刷逻辑与区块索引由 [MagnumTorchManager] 统一处理。
 */
class MagnumTorchBlock : RebarBlock, EntityHolderRebarBlock, InteractRebarBlockHandler {

    /** 视觉完全由展示实体实现，不需要 Rebar 的默认方块贴图实体。 */
    override var disableBlockTextureEntity = true

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        spawnDisplay()
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        if (getHeldEntityUuid(TORCH_DISPLAY) == null) spawnDisplay()
    }

    private fun spawnDisplay() {
        if (!isChunkLoaded) return
        // 以方块中心为缩放原点：柄底 y=0 缩放后位于 0.5-0.5*SCALE_VERTICAL，
        // 再下移 BASE_OFFSET 使其与方块底面（下方支撑方块顶面）齐平。
        val transform = TransformBuilder()
            .translate(0.0, BASE_OFFSET, 0.0)
            .scale(SCALE_HORIZONTAL, SCALE_VERTICAL, SCALE_HORIZONTAL)

        val display = BlockDisplayBuilder()
            .blockData(Material.SOUL_TORCH.createBlockData())
            .transformation(transform)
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

    /** 空手右键显示作用范围；手持物品时不拦截，允许正常的建造/交互。 */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND || event.action != Action.RIGHT_CLICK_BLOCK) return
        if (event.useItemInHand() == Event.Result.DENY) return
        val held = event.player.inventory.getItem(EquipmentSlot.HAND)
        if (!held.isEmpty) return

        event.setUseInteractedBlock(Event.Result.DENY)
        MagnumTorchManager.showArea(event.player, block)
    }

    companion object {
        private const val TORCH_DISPLAY = "torch_display"
        private const val VIEW_RANGE = 1.0f

        /** 横向放大倍率：原版火把柄宽 2 像素 → 4 像素（比普通火把宽 1 倍）。 */
        private const val SCALE_HORIZONTAL = 2.0

        /** 纵向放大倍率：比普通火把高 1.4 倍（1.3~1.5 倍区间）。 */
        private const val SCALE_VERTICAL = 1.4

        /** 形变后柄底与方块底面对齐所需的竖直偏移（格）：0.5*1.4 - 1.0 = -0.3。 */
        private const val BASE_OFFSET = 0.5 * SCALE_VERTICAL - 1.0
    }
}

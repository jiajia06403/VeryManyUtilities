package io.github.verymanyutilities.trading

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer

/**
 * 贸易站（Trading Post，ExU 1.7.10）：汇总附近原版村民的全部交易，右键打开界面后可直接点击条目远程交易。
 *
 * 方块本身不保存状态；扫描、价格与交易逻辑在 [TradingPostManager]，界面在 [TradingPostGui]。
 */
class TradingPostBlock : RebarBlock, InteractRebarBlockHandler {

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context)

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        // 仅处理主手右键方块。
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return
        // 潜行并手持方块时交给原版正常放置，避免挡住建筑操作。
        if (player.isSneaking && event.isBlockInHand) return

        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        TradingPostGui.open(player, this)
    }
}

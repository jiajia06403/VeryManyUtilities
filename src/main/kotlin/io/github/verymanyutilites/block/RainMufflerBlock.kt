package io.github.verymanyutilites.block

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.verymanyutilites.sound.RainMufflerManager
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer

/**
 * 雨声消音器（仿若无雨）：范围内玩家客户端按晴天渲染（无雨声、无雨粒子）。
 *
 * 空手右键切换个人静雨模式：开启后随身生效，与方块位置无关。
 */
class RainMufflerBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context), InteractRebarBlockHandler {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (!event.action.isRightClick || event.hand != EquipmentSlot.HAND) return
        if (event.useInteractedBlock() == Event.Result.DENY ||
            event.useItemInHand() == Event.Result.DENY
        ) return

        // 只有空手右键才切换个人静雨模式，手持物品时交还原版/其他交互。
        val held = event.item
        if (held != null && !held.type.isAir) return

        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        RainMufflerManager.togglePersonal(event.player)
    }
}

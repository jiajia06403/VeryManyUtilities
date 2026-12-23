package io.github.verymanyutilites.castle

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.verymanyutilites.VmuKeys
import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 城堡门（暮色森林 Castle Door 的服务端复刻）。
 *
 * 状态机与暮色森林 `CastleDoorBlock` 一致：
 * - [active]：已激活，等待下一次状态切换（[transitionAt] 时刻）；
 * - [vanished]：已暂时消失，物理方块为空气，但 Rebar 方块数据仍保留在原位，
 *   因此该位置依然被占用，到时间后会恢复为原方块；
 * - 状态与切换时刻写入 Rebar 方块 PDC，区块卸载 / 服务器重启后仍能恢复。
 *
 * 具体调度与相邻传播由 [CastleDoorManager] 统一处理。
 */
class CastleDoorBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context), InteractRebarBlockHandler {

    /** 只使用原版方块材质，不需要 Rebar 的自定义方块贴图实体。 */
    override var disableBlockTextureEntity = true

    /** 对应暮色森林的 `active` 状态。 */
    internal var active: Boolean = false

    /** 对应暮色森林的 `vanished` 状态。 */
    internal var vanished: Boolean = false

    /** 下一次状态切换的世界刻（`world.fullTime`）；-1 表示当前没有待处理的切换。 */
    internal var transitionAt: Long = -1L

    /** 上一 tick 是否检测到红石信号，用于只在信号上升沿触发。 */
    internal var wasPowered: Boolean = false

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    ) {
        active = pdc.get(VmuKeys.CASTLE_DOOR_ACTIVE, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: false
        vanished = pdc.get(VmuKeys.CASTLE_DOOR_VANISHED, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: false
        transitionAt = pdc.get(VmuKeys.CASTLE_DOOR_TRANSITION, PersistentDataType.LONG) ?: -1L
    }

    override fun write(pdc: PersistentDataContainer) {
        pdc.set(VmuKeys.CASTLE_DOOR_ACTIVE, PersistentDataType.BYTE, if (active) 1 else 0)
        pdc.set(VmuKeys.CASTLE_DOOR_VANISHED, PersistentDataType.BYTE, if (vanished) 1 else 0)
        pdc.set(VmuKeys.CASTLE_DOOR_TRANSITION, PersistentDataType.LONG, transitionAt)
    }

    /**
     * 右键触发：与暮色森林一致，消失中或已激活时再次右键无效。
     * 无论是否成功触发都拦截本次交互，避免手持方块 / 物品在门上误用。
     */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)

        if (CastleDoorManager.tryActivate(this)) {
            player.swingHand(EquipmentSlot.HAND)
        }
    }
}

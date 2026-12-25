package io.github.verymanyutilities.shears

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import org.bukkit.GameMode
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * 精密剪刀（Precision Shears）。
 *
 * 基材仍是原版 `minecraft:shears`，Rebar 只额外写入物品 key、名称、LORE、CustomModelData 与
 * 耐久 / 堆叠组件，不替换 `minecraft:tool` 等原版组件，因此原版剪刀的全部行为（剪羊毛 / 哞菇、
 * 雕刻南瓜、对树叶 / 羊毛 / 蜘蛛网 / 藤蔓 / 草等的剪切速度与掉落）自动保留。
 * 本类只补充潜行 + 右键的瞬间破坏。
 */
class PrecisionShearsItem(stack: ItemStack) : RebarItem(stack), InteractRebarItemHandler {

    /**
     * 潜行 + 右键方块：目标可采集且冷却已结束时瞬间破坏。
     *
     * 使用 Paper 的 `Player#breakBlock` 走完整玩家破坏流程：触发 `BlockBreakEvent`
     * （Rebar 方块保护与保护插件可取消）、播放破坏音效 / 粒子、计算掉落与经验、
     * 并由原版 `ShearsItem#mineBlock` 恰好扣除 1 点耐久（创造模式不扣）。
     * 掉落物入包见 [PrecisionShearsListener]。
     */
    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        if (priority != EventPriority.NORMAL) return
        if (event.hand != EquipmentSlot.HAND) return
        if (!event.action.isRightClick) return
        val player = event.player
        if (!player.isSneaking) return
        if (player.gameMode == GameMode.SPECTATOR) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val block = event.clickedBlock ?: return
        val stack = event.item ?: return
        if (!PrecisionShearsRules.isPrecisionShears(stack)) return
        if (!PrecisionShearsRules.canHarvest(block)) return
        if (!PrecisionShearsRules.isReady(stack, player.world)) return

        // 拦截原版交互（例如剪南瓜 / 打开容器），由 breakBlock 统一处理。
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        if (player.breakBlock(block)) {
            player.swingHand(EquipmentSlot.HAND)
        }
    }
}

package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.config.RebarConfig
import io.github.pylonmc.rebar.content.guide.RebarGuide.Companion.playGuideSound
import io.github.pylonmc.rebar.guide.button.ItemButton
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.invui.Click
import xyz.xenondevs.invui.item.AbstractBoundItem
import xyz.xenondevs.invui.item.Item
import xyz.xenondevs.invui.item.ItemProvider

/**
 * 固定发放指定状态徽章的指南按钮。
 *
 * Rebar 自带的 [ItemButton] 在作弊发放时始终取 schema 模板，无法区分同一物品的不同状态，
 * 因此展示、配方 / 用途页、研究解锁仍委托给它，只有作弊发放改用 [givenStack]。
 */
class SigilGuideButton(
    displayStack: ItemStack,
    private val givenStack: ItemStack,
) : AbstractBoundItem() {

    private val delegate: Item = ItemButton.of(displayStack.clone())

    override fun getItemProvider(player: Player): ItemProvider = delegate.getItemProvider(player)

    override fun handleClick(clickType: ClickType, player: Player, click: Click) {
        if (!player.hasPermission("rebar.guide.cheat") || clickType !in CHEAT_CLICKS) {
            delegate.handleClick(clickType, player, click)
            return
        }
        val stack = givenStack.clone().apply { amount = 1 }
        when (clickType) {
            ClickType.SHIFT_LEFT, ClickType.SWAP_OFFHAND -> player.give(stack)
            ClickType.MIDDLE -> player.setItemOnCursor(stack)
            ClickType.CONTROL_DROP -> player.dropItem(stack)
            ClickType.DROP -> if (player.itemOnCursor.isEmpty) player.setItemOnCursor(stack)
            else -> return
        }
        player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
    }

    companion object {
        private val CHEAT_CLICKS = setOf(
            ClickType.SHIFT_LEFT,
            ClickType.SWAP_OFFHAND,
            ClickType.MIDDLE,
            ClickType.CONTROL_DROP,
            ClickType.DROP,
        )
    }
}

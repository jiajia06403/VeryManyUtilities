package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.config.RebarConfig
import io.github.pylonmc.rebar.content.guide.RebarGuide.Companion.playGuideSound
import io.github.pylonmc.rebar.guide.button.ItemButton
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.invui.Click
import xyz.xenondevs.invui.item.AbstractBoundItem
import xyz.xenondevs.invui.item.Item
import xyz.xenondevs.invui.item.ItemProvider

/**
 * 展示并发放工具变体（如莫比乌斯锭变体）的指南按钮。
 *
 * [displayStack] 必须与静态配方结果完全一致（不要在它本体上追加 lore，否则
 * Rebar 的 ItemRecipesPage 用 `recipe.isOutput(stack)` / `isSimilar` 反查不到配方）；
 * 展示标签通过 [ItemButton] 的 preDisplayDecorator 在每次显示的 clone 上追加。
 * 作弊发放时改用 [givenStack]（与 [displayStack] 通常为同一构造结果），
 * 其余点击（配方页、用途页、研究解锁等）委托给 [ItemButton]。
 */
class ToolVariantGuideButton(
    displayStack: ItemStack,
    private val givenStack: ItemStack,
    label: Component,
) : AbstractBoundItem() {

    private val delegate: Item = ItemButton.of(displayStack.clone()) { stack, _ ->
        ItemStackBuilder.of(stack).lore(label)
        stack
    }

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

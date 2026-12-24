package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.config.RebarConfig
import io.github.pylonmc.rebar.content.guide.RebarGuide.Companion.guideHints
import io.github.pylonmc.rebar.content.guide.RebarGuide.Companion.playGuideSound
import io.github.pylonmc.rebar.guide.button.ItemButton
import io.github.pylonmc.rebar.guide.pages.item.ItemRecipesPage
import io.github.pylonmc.rebar.guide.pages.item.ItemUsagesPage
import io.github.pylonmc.rebar.guide.pages.research.ResearchItemsPage
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.research.Research.Companion.canCraft
import io.github.pylonmc.rebar.item.research.Research.Companion.canUse
import io.github.pylonmc.rebar.item.research.Research.Companion.researchPoints
import io.github.pylonmc.rebar.util.gui.unit.UnitFormat
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.invui.Click
import xyz.xenondevs.invui.item.AbstractBoundItem
import xyz.xenondevs.invui.item.ItemProvider

/**
 * 指南中展示城堡门变体（空框架 / 已填充方块）的按钮（参照 RebarIllumination 的 `LampVariantButton`）。
 *
 * 为什么不直接用 Rebar 的 [ItemButton]：它的取物逻辑（`getCheatItemStack`）对 Rebar 物品调用
 * `schema.createNewItemStack()`，会丢弃物品 PDC 中的填充方块，导致从指南拿到的永远是
 * 「铁块空框架」模板，而不是按钮上展示的已填充城堡门。
 *
 * 因此这里自己做按钮：
 *  - 展示与取物都用按钮保存的 stack 副本，完整保留填充 PDC 与覆盖后的 ITEM_MODEL；
 *  - 其余交互（左键看配方 / 右键看用途、未研究时显示屏障与解锁提示、Shift 左键花研究点解锁、
 *    Shift + 右键跳到研究页）逐条对齐 `ItemButton`，避免生存服玩家在指南里无法解锁 / 无法查看。
 */
class CastleDoorVariantButton(private val stack: ItemStack) : AbstractBoundItem() {

    /** 复制一份变体 stack，按需改数量（填充数据与外观始终保留）。 */
    private fun copy(amount: Int = stack.amount): ItemStack =
        stack.clone().apply { this.amount = amount }

    @Suppress("UnstableApiUsage")
    override fun getItemProvider(player: Player): ItemProvider {
        val display = copy()
        val schema = RebarItemSchema.fromStack(display) ?: return ItemStackBuilder.of(display)

        val builder = ItemStackBuilder.of(display)
        if (schema.isDisabled) {
            builder.set(DataComponentTypes.ITEM_MODEL, Material.STRUCTURE_VOID.key)
            return builder
        }

        if (!player.canCraft(schema)) {
            // 未研究：与 Rebar 一致，显示屏障 + 第一行解锁提示。
            builder.set(DataComponentTypes.ITEM_MODEL, Material.BARRIER.key)
                .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false)

            val research = schema.research
            val cost = research?.cost
            if (research != null) {
                val loreLine = if (cost != null) {
                    Component.translatable(
                        "rebar.guide.button.item.not-researched."
                                + if (cost > player.researchPoints) "not-enough-points" else "enough-points",
                        RebarArgument.of("research_name", research.name),
                        RebarArgument.of("player_points", player.researchPoints),
                        RebarArgument.of("unlock_cost", UnitFormat.RESEARCH_POINTS.format(cost))
                    )
                } else {
                    Component.translatable(
                        "${research.key.namespace}.researches.${research.key.key}.unlock-instructions"
                    )
                }
                val lore = builder.lore()?.lines()?.toMutableList() ?: mutableListOf()
                lore.add(0, loreLine)
                builder.clearLore()
                builder.lore(lore)
            }
            if (player.guideHints) {
                builder.lore(Component.translatable("rebar.guide.button.item.hints.unresearched"))
            }
            return builder
        }

        return builder
    }

    override fun handleClick(clickType: ClickType, player: Player, click: Click) {
        val canCheat = player.hasPermission("rebar.guide.cheat")
        when (clickType) {
            ClickType.LEFT -> openPage(player, ItemRecipesPage(stack).takeIf { it.pages.isNotEmpty() })

            ClickType.RIGHT -> openPage(player, ItemUsagesPage(stack).takeIf { it.pages.isNotEmpty() })

            ClickType.SHIFT_LEFT -> {
                if (canCheat) {
                    give(player, stack.maxStackSize)
                } else {
                    unlockResearch(player)
                }
            }

            ClickType.SHIFT_RIGHT -> {
                val schema = RebarItemSchema.fromStack(stack) ?: return
                val research = schema.research ?: return
                if (!player.canUse(schema)) {
                    ResearchItemsPage(research).open(player)
                    player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
                }
            }

            ClickType.MIDDLE -> {
                if (!canCheat) return
                player.setItemOnCursor(copy(stack.maxStackSize))
                player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
            }

            ClickType.DROP -> {
                if (!canCheat) return
                val one = copy(1)
                if (player.itemOnCursor.isEmpty) {
                    player.setItemOnCursor(one)
                    player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
                } else if (player.itemOnCursor.isSimilar(one)) {
                    player.itemOnCursor.add()
                    player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
                }
            }

            ClickType.CONTROL_DROP -> {
                if (!canCheat) return
                player.dropItem(copy(stack.maxStackSize))
                player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
            }

            ClickType.SWAP_OFFHAND -> {
                if (!canCheat) return
                give(player, 1)
            }

            else -> {}
        }
    }

    private fun openPage(player: Player, page: io.github.pylonmc.rebar.guide.pages.base.GuidePage?) {
        if (page == null) return
        page.open(player)
        player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)
    }

    private fun unlockResearch(player: Player) {
        val schema = RebarItemSchema.fromStack(stack) ?: return
        val research = schema.research ?: return
        val cost = research.cost ?: return
        if (research.isResearchedBy(player)) return
        if (cost > player.researchPoints) return

        research.addTo(player, false)
        player.researchPoints -= cost
        playSound(player)
    }

    private fun playSound(player: Player) = player.playGuideSound(RebarConfig.GuideConfig.CLICK_BUTTON_SOUND)

    /** 直接给物品；背包放不下就掉在脚下（Rebar 的 `player.give` 等价实现）。 */
    private fun give(player: Player, amount: Int) {
        val leftovers = player.inventory.addItem(copy(amount))
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
        playSound(player)
    }
}

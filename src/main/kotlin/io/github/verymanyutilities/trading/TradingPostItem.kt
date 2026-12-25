package io.github.verymanyutilities.trading

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilities.formatNumber
import org.bukkit.inventory.ItemStack

/** 贸易站物品（名称与 lore 使用语言文件中的 `item.trading_post.name/lore`）。 */
class TradingPostItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = TradingPostConfig.settings
        return listOf(
            RebarArgument.of("radius", formatNumber(settings.radius)),
            RebarArgument.of("max_villagers", settings.maxVillagers),
        )
    }
}

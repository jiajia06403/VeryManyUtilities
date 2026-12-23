package io.github.verymanyutilites.item

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilites.VmuConfig
import io.github.verymanyutilites.formatNumber
import org.bukkit.inventory.ItemStack

/** 雨声消音器物品：在 lore 中显示配置的作用半径。 */
class RainMufflerItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = VmuConfig.rainMuffler
        return listOf(
            RebarArgument.of("radius", formatNumber(settings.radius)),
        )
    }
}

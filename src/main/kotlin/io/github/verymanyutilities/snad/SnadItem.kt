package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** 子沙物品：在 lore 中显示配置的生长次数与最大高度。 */
class SnadItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = SnadConfig.settings
        return listOf(
            RebarArgument.of("growth_ticks", settings.growthTicks.toString()),
            RebarArgument.of("extra_height", settings.extraHeight.toString()),
            RebarArgument.of("max_height", settings.maxHeight.toString()),
        )
    }
}

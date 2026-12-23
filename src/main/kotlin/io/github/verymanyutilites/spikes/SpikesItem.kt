package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilites.formatNumber
import org.bukkit.inventory.ItemStack

/** 锥刺物品：仅用于在 lore 中显示配置的伤害量与触发间隔。 */
class SpikesItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = SpikesConfig.settings
        return listOf(
            RebarArgument.of("damage", formatNumber(settings.damage)),
            RebarArgument.of("interval", formatNumber(settings.intervalTicks / 20.0)),
        )
    }
}

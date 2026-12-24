package io.github.verymanyutilities.spikes

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilities.formatNumber
import org.bukkit.inventory.ItemStack

/** 锥刺物品：在 lore 中显示该类型配置的伤害量。 */
class SpikesItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val type = SpikeType.byKey(key) ?: return emptyList()
        val settings = SpikesConfig.settings
        return listOf(
            RebarArgument.of("damage", formatNumber(settings.damage(type))),
        )
    }
}

package io.github.verymanyutilites.item

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilites.VmuConfig
import io.github.verymanyutilites.formatNumber
import io.github.verymanyutilites.formatPercent
import io.github.verymanyutilites.sound.SoundMufflerManager
import org.bukkit.inventory.ItemStack

/** 消音器物品：仅用于在 lore 中显示配置的半径与衰减比例。 */
class SoundMufflerItem(stack: ItemStack) : RebarItem(stack) {

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = VmuConfig.soundMuffler
        return listOf(
            RebarArgument.of("radius", formatNumber(settings.radius)),
            RebarArgument.of("reduction", formatPercent(settings.reduction)),
            RebarArgument.of("threshold", formatNumber(SoundMufflerManager.MUTE_THRESHOLD.toDouble())),
        )
    }
}

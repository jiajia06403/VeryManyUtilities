package io.github.verymanyutilities

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.item.AngelBlockItem
import io.github.verymanyutilities.item.RainMufflerItem
import io.github.verymanyutilities.item.SoundMufflerItem
import org.bukkit.Material

object VmuItems {

    fun initialize() {
        if (VmuEnabled.isEnabled(VmuKeys.ANGEL_BLOCK)) {
            RebarItem.register(
                AngelBlockItem::class.java,
                ItemStackBuilder.rebar(Material.BLACK_WOOL, VmuKeys.ANGEL_BLOCK).build(),
            ).withBlock(VmuKeys.ANGEL_BLOCK)
        }

        if (VmuEnabled.isEnabled(VmuKeys.SOUND_MUFFLER)) {
            RebarItem.register(
                SoundMufflerItem::class.java,
                ItemStackBuilder.rebar(Material.WHITE_WOOL, VmuKeys.SOUND_MUFFLER).build(),
            ).withBlock(VmuKeys.SOUND_MUFFLER)
        }

        if (VmuEnabled.isEnabled(VmuKeys.RAIN_MUFFLER)) {
            RebarItem.register(
                RainMufflerItem::class.java,
                ItemStackBuilder.rebar(Material.LIGHT_BLUE_WOOL, VmuKeys.RAIN_MUFFLER).build(),
            ).withBlock(VmuKeys.RAIN_MUFFLER)
        }
    }
}

package io.github.verymanyutilites

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilites.item.AngelBlockItem
import io.github.verymanyutilites.item.RainMufflerItem
import io.github.verymanyutilites.item.SoundMufflerItem
import org.bukkit.Material

object VmuItems {

    fun initialize() {
        RebarItem.register(
            AngelBlockItem::class.java,
            ItemStackBuilder.rebar(Material.QUARTZ_BLOCK, VmuKeys.ANGEL_BLOCK).build(),
        ).withBlock(VmuKeys.ANGEL_BLOCK)

        RebarItem.register(
            SoundMufflerItem::class.java,
            ItemStackBuilder.rebar(Material.WHITE_WOOL, VmuKeys.SOUND_MUFFLER).build(),
        ).withBlock(VmuKeys.SOUND_MUFFLER)

        RebarItem.register(
            RainMufflerItem::class.java,
            ItemStackBuilder.rebar(Material.LIGHT_BLUE_WOOL, VmuKeys.RAIN_MUFFLER).build(),
        ).withBlock(VmuKeys.RAIN_MUFFLER)
    }
}

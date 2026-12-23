package io.github.verymanyutilites

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilites.item.AngelBlockItem
import io.github.verymanyutilites.item.SoundMufflerItem
import io.github.verymanyutilites.item.WateringCanItem
import org.bukkit.Material

object VmuItems {

    fun initialize() {
        RebarItem.register(
            AngelBlockItem::class.java,
            ItemStackBuilder.rebar(Material.QUARTZ_BLOCK, VmuKeys.ANGEL_BLOCK).build(),
        ).withBlock(VmuKeys.ANGEL_BLOCK)

        RebarItem.register(
            SoundMufflerItem::class.java,
            ItemStackBuilder.rebar(Material.NOTE_BLOCK, VmuKeys.SOUND_MUFFLER).build(),
        ).withBlock(VmuKeys.SOUND_MUFFLER)

        RebarItem.register(
            WateringCanItem::class.java,
            ItemStackBuilder.rebar(Material.IRON_INGOT, VmuKeys.WATERING_CAN).build(),
        )

        RebarItem.register(
            WateringCanItem::class.java,
            ItemStackBuilder.rebar(Material.GOLD_INGOT, VmuKeys.WATERING_CAN_REINFORCED).build(),
        )
    }
}

package io.github.verymanyutilites.cursed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuGuide
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.VmuResearch
import org.bukkit.Material

/**
 * 诅咒之土（Cursed Earth，复古 ExU）模块入口。
 *
 * 注册物品、方块、刷怪管理器、研究与指南页。按需求暂不提供合成配方。
 */
object CursedEarth {

    fun initialize() {
        val plugin = VeryManyUtilitesAddon.instance

        // 物品与方块材质必须一致（Rebar 的放置校验）。
        RebarItem.register(
            CursedEarthItem::class.java,
            ItemStackBuilder.rebar(Material.NETHERRACK, VmuKeys.CURSED_EARTH).build(),
        ).withBlock(VmuKeys.CURSED_EARTH)
        RebarBlock.register(CursedEarthBlock::class.java, Material.NETHERRACK, VmuKeys.CURSED_EARTH)

        CursedEarthManager.initialize(plugin)

        VmuResearch.register(
            key = VmuKeys.CURSED,
            icon = Material.NETHERRACK,
            cost = 25,
            unlocks = listOf(VmuKeys.CURSED_EARTH),
        )

        val page = SimpleStaticGuidePage(VmuKeys.CURSED)
        RebarRegistry.ITEMS[VmuKeys.CURSED_EARTH]?.createNewItemStack()?.let { page.addItem(it) }
        VmuGuide.addCategory(page, VmuKeys.CURSED_EARTH, Material.NETHERRACK)
    }
}

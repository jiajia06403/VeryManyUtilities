package io.github.verymanyutilities.cursed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material

/**
 * 诅咒之土（Cursed Earth，复古 ExU）模块入口。
 *
 * 注册物品、方块、刷怪管理器、研究与指南页。按需求暂不提供合成配方。
 */
object CursedEarth {

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.CURSED_EARTH)) return
        val plugin = VeryManyUtilitiesAddon.instance

        // 物品与方块材质必须一致（Rebar 的放置校验）。
        RebarItem.register(
            CursedEarthItem::class.java,
            ItemStackBuilder.rebar(Material.NETHERRACK, VmuKeys.CURSED_EARTH).build(),
        ).withBlock(VmuKeys.CURSED_EARTH)
        RebarBlock.register(CursedEarthBlock::class.java, Material.NETHERRACK, VmuKeys.CURSED_EARTH)

        CursedEarthManager.initialize(plugin)

        // cursed 研究由主入口统一登记（同时解锁诅咒之土与邪恶点滴），避免此处重复注册。
        VmuGuide.addItem(VmuKeys.CURSED_EARTH)
    }
}

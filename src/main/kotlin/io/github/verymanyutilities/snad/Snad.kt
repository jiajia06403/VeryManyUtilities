package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 子沙（Snad）模块入口。
 *
 * 注册三种子沙：普通子沙（沙子）、红子沙（红沙）、灵魂子沙（灵魂沙），
 * 以及随机刻生长管理器；研究与指南统一使用新建的「农业/种植」分类。
 * 三种变体共用 `settings/snad.yml` 配置，并各自受 `enabled.yml` 总开关控制。
 */
object Snad {

    fun initialize() {
        val plugin = VeryManyUtilitiesAddon.instance
        val registered = buildList {
            if (VmuEnabled.isEnabled(VmuKeys.SNAD)) {
                registerVariant(VmuKeys.SNAD, Material.SAND, SnadBlock::class.java)
                add(VmuKeys.SNAD)
            }
            if (VmuEnabled.isEnabled(VmuKeys.RED_SNAD)) {
                registerVariant(VmuKeys.RED_SNAD, Material.RED_SAND, SnadBlock::class.java)
                add(VmuKeys.RED_SNAD)
            }
            if (VmuEnabled.isEnabled(VmuKeys.SOUL_SNAD)) {
                registerVariant(VmuKeys.SOUL_SNAD, Material.SOUL_SAND, SoulSnadBlock::class.java)
                add(VmuKeys.SOUL_SNAD)
            }
        }
        if (registered.isEmpty()) return

        // 配方产物来自物品注册表，必须在上面的物品注册之后才能注册。
        SnadRecipes.register(registered)
        SnadManager.initialize(plugin)

        VmuResearch.register(
            key = VmuKeys.FARMING,
            icon = Material.WHEAT,
            cost = 25,
            unlocks = registered,
        )
        registered.forEach { VmuGuide.addItem(it) }
    }

    private fun registerVariant(
        key: NamespacedKey,
        material: Material,
        blockClass: Class<out RebarBlock>,
    ) {
        // 物品与方块材质必须一致（Rebar 的放置校验）；以对应原版沙类方块为物理载体。
        RebarItem.register(
            SnadItem::class.java,
            ItemStackBuilder.rebar(material, key).build(),
        ).withBlock(key)
        RebarBlock.register(blockClass, material, key)
    }
}

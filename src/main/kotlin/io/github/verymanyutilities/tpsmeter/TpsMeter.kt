package io.github.verymanyutilities.tpsmeter

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

/**
 * TPS 计量器（TPS Meter，Utilitarian）模块入口。
 *
 * 配方与原版一致：`" C " / "CVC" / " C "`，C = 比较器，V = 黑曜石。
 * 研究与指南归入红石分类（研究解锁由 [io.github.verymanyutilities.redstone.Redstone] 统一注册）。
 */
object TpsMeter {

    /** 物品与方块材质必须一致（Rebar 的放置校验）；以标靶作为红石信号载体。 */
    private val MATERIAL: Material = Material.TARGET

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.TPS_METER)) return
        RebarItem.register(
            TpsMeterItem::class.java,
            ItemStackBuilder.rebar(MATERIAL, VmuKeys.TPS_METER).build(),
        ).withBlock(VmuKeys.TPS_METER)
        RebarBlock.register(TpsMeterBlock::class.java, MATERIAL, VmuKeys.TPS_METER)

        registerRecipe()
        VmuGuide.addItem(VmuKeys.TPS_METER)
    }

    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.TPS_METER]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/tps_meter")
        val recipe = ShapedRecipe(key, result)
            .shape(" C ", "CVC", " C ")
            .setIngredient('C', Material.COMPARATOR)
            .setIngredient('V', Material.OBSIDIAN)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }
}

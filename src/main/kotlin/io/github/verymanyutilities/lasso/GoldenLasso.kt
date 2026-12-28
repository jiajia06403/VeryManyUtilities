package io.github.verymanyutilities.lasso

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

/**
 * 黄金套索模块入口（仅注册物品、配方与监听；研究 / 指南由主入口统一登记）。
 */
object GoldenLasso {

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.GOLDEN_LASSO)) return
        registerItem()
        registerRecipe()
        GoldenLassoListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    private fun registerItem() {
        RebarItem.register(GoldenLassoItem::class.java, GoldenLassoItem.newLasso())
    }

    /**
     * 合成配方 `"GSG" / "SPS" / "GSG"`（按 mcmod 资料：金粒 ×4 + 线 ×4 + 末影珍珠 ×1，注意不是末影之眼）。
     *
     * 走 Rebar 的 [ShapedRecipeType] 注册（与 [io.github.verymanyutilities.VmuRecipes] 的原版有序配方写法一致），
     * 这样配方会同时登记进 Rebar 的配方系统（研究 / 指南配方页可见）。
     */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.GOLDEN_LASSO]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/golden_lasso")
        val recipe = ShapedRecipe(key, result)
            .shape("GSG", "SPS", "GSG")
            .setIngredient('G', Material.GOLD_NUGGET)
            .setIngredient('S', Material.STRING)
            .setIngredient('P', Material.ENDER_PEARL)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }
}

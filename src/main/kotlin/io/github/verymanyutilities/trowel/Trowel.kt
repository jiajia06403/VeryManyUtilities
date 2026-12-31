package io.github.verymanyutilities.trowel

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
 * 瓦刀模块入口（仅注册物品与配方；研究 / 指南由主入口统一登记）。
 */
object Trowel {

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.TROWEL)) return
        registerItem()
        registerRecipe()
    }

    private fun registerItem() {
        RebarItem.register(TrowelItem::class.java, TrowelItem.newTrowel())
    }

    /**
     * 合成配方 `"  I" / " B " / "S  "`（与 ExU2 1.10.2 `XU2Entries.trowel` 完全一致：
     * `"  i" / " s " / "t  "`，i = 铁锭，s = 石头按钮，t = 木棍，斜向摆放）。
     *
     * 走 Rebar 的 [ShapedRecipeType] 注册（与黄金套索配方写法一致），
     * 配方会同时登记进 Rebar 的配方系统（研究 / 指南配方页可见）。
     */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.TROWEL]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/trowel")
        val recipe = ShapedRecipe(key, result)
            .shape("  I", " B ", "S  ")
            .setIngredient('I', Material.IRON_INGOT)
            .setIngredient('B', Material.STONE_BUTTON)
            .setIngredient('S', Material.STICK)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }
}

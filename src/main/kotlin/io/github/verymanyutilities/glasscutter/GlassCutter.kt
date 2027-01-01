package io.github.verymanyutilities.glasscutter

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
 * 玻璃切割刀模块入口（仅注册物品、配方与监听；研究 / 指南由主入口统一登记）。
 *
 * 对齐 ExU2 1.10.2：
 * - 玻璃切割刀配方（有序）：`"  i" / " si" / "i  "`，i = 铁锭 ×3，s = 木棍 ×1。
 * （末影碎片物品与其无序配方已随 0.2.x 移除，切割刀只保留玻璃采集功能。）
 */
object GlassCutter {

    fun initialize() {
        if (VmuEnabled.isEnabled(VmuKeys.GLASS_CUTTER)) {
            RebarItem.register(GlassCutterItem::class.java, GlassCutterItem.newCutter())
        }
        registerGlassCutterRecipe()
        GlassCutterListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VmuKeys.GLASS_CUTTER.namespace, "crafting/$name")

    /** 玻璃切割刀：铁锭 ×3 + 木棍 ×1，形状 `"  i" / " si" / "i  "`（ExU2 `XU2Entries`）。 */
    private fun registerGlassCutterRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.GLASS_CUTTER]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey("glass_cutter"), result)
            .shape("  i", " si", "i  ")
            .setIngredient('i', Material.IRON_INGOT)
            .setIngredient('s', Material.STICK)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }
}

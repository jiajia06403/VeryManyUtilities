package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapelessRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 子沙配方：2 个对应的原版沙类方块（无序）→ 1 个对应子沙。
 *
 * - 普通子沙：2 沙子 → 子沙
 * - 红子沙：2 红沙 → 红子沙
 * - 灵魂子沙：2 灵魂沙 → 灵魂子沙
 *
 * 与 [io.github.verymanyutilities.compressed.CompressedRecipes] 同样的原因，不能直接用
 * `ShapelessRebarRecipe.fromVanilla`：同材质 `Material.SAND` 还被子沙自身与 8 级压缩沙子复用，
 * `MaterialChoice` 会误匹配到 Rebar 物品。这里显式提供所有原料都为 `exactChoice` 的 Bukkit 配方，
 * Rebar 侧则用 `ItemTypeWrapper.Vanilla`（本身已排除 Rebar 物品）精确匹配对应原版方块。
 */
internal object SnadRecipes {

    /** 子沙 key → 合成原料材质。 */
    private val baseMaterials = mapOf(
        VmuKeys.SNAD to Material.SAND,
        VmuKeys.RED_SNAD to Material.RED_SAND,
        VmuKeys.SOUL_SNAD to Material.SOUL_SAND,
    )

    fun register(keys: List<NamespacedKey>) {
        for (key in keys) {
            val material = baseMaterials[key] ?: continue
            val result = RebarRegistry.ITEMS[key]?.createNewItemStack() ?: continue
            registerVariant(key, material, result)
        }
    }

    private fun registerVariant(key: NamespacedKey, baseMaterial: Material, result: ItemStack) {
        val recipeKey = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/${key.key}")
        val ingredient = ItemChoice.fuzzy(ItemTypeWrapper.Vanilla(baseMaterial))
        val bukkitRecipe = ShapelessRecipe(recipeKey, result).apply {
            addIngredient(RecipeChoice.exactChoice(ItemStack.of(baseMaterial)))
            addIngredient(RecipeChoice.exactChoice(ItemStack.of(baseMaterial)))
        }

        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                ingredients = listOf(ingredient, ingredient),
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "",
                key = recipeKey,
                bukkitRecipe = bukkitRecipe,
            )
        )
    }
}

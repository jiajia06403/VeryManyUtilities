package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapelessRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 商人地毯配方（对齐 Utilitarian）：
 * - 对应颜色原版地毯 ×1 + 任意小花 ×1 → 同色商人地毯（无序）；
 * - 同色商人地毯 ×1 + 绊线钩 ×1 → 同色陷阱商人地毯（无序）。
 *
 * 与 [io.github.verymanyutilities.snad.SnadRecipes] 同理，Rebar 侧用 `ItemTypeWrapper.Vanilla`
 * 精确匹配原版地毯，Bukkit 侧用 `exactChoice`，避免把同材质的 Rebar 商人地毯当成原版地毯。
 */
internal object TraderCarpetRecipes {

    private const val GROUP_NORMAL = "trader_carpet"
    private const val GROUP_TRAPPED = "trapped_trader_carpet"

    fun register() {
        for (color in TraderCarpetColor.entries) {
            registerNormal(color)
            registerTrapped(color)
        }
    }

    /** 原版地毯 + 任意小花 → 商人地毯。 */
    private fun registerNormal(color: TraderCarpetColor) {
        val key = color.key(trapped = false)
        val result = RebarRegistry.ITEMS[key]?.createNewItemStack() ?: return
        val recipeKey = recipeKey("trader_carpet_${color.id}")

        val carpetChoice = ItemChoice.fuzzy(ItemTypeWrapper.Vanilla(color.carpet))
        val flowerChoice = ItemChoice.builder().apply {
            Tag.SMALL_FLOWERS.values.forEach { addFuzzy(ItemTypeWrapper.Vanilla(it)) }
        }.build()

        val bukkitRecipe = ShapelessRecipe(recipeKey, result).apply {
            addIngredient(RecipeChoice.exactChoice(ItemStack.of(color.carpet)))
            addIngredient(RecipeChoice.MaterialChoice(Tag.SMALL_FLOWERS.values.toList()))
        }

        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                ingredients = listOf(carpetChoice, flowerChoice),
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = GROUP_NORMAL,
                key = recipeKey,
                bukkitRecipe = bukkitRecipe,
            )
        )
    }

    /** 商人地毯 + 绊线钩 → 陷阱商人地毯；普通地毯被禁用时跳过。 */
    private fun registerTrapped(color: TraderCarpetColor) {
        val normalKey = color.key(trapped = false)
        val result = RebarRegistry.ITEMS[color.key(trapped = true)]?.createNewItemStack() ?: return
        val normalSchema = RebarRegistry.ITEMS[normalKey] ?: return
        val recipeKey = recipeKey("trapped_trader_carpet_${color.id}")

        val carpetChoice = ItemChoice.fuzzy(ItemTypeWrapper(normalSchema))
        val hookChoice = ItemChoice.fuzzy(ItemTypeWrapper.Vanilla(Material.TRIPWIRE_HOOK))

        val bukkitRecipe = ShapelessRecipe(recipeKey, result).apply {
            addIngredient(RecipeChoice.exactChoice(normalSchema.createNewItemStack()))
            addIngredient(RecipeChoice.exactChoice(ItemStack.of(Material.TRIPWIRE_HOOK)))
        }

        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                ingredients = listOf(carpetChoice, hookChoice),
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = GROUP_TRAPPED,
                key = recipeKey,
                bukkitRecipe = bukkitRecipe,
            )
        )
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")
}

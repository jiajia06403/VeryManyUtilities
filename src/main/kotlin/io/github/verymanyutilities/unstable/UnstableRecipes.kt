package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 分割徽章 / 不稳定金属相关配方。
 *
 * - `I / S / D`：铁锭 + 分割徽章(不消耗) + 钻石 → 不稳定金属锭 / 莫比乌斯锭（动态结果，见 [UnstableRecipeListener]）；
 * - `G / S / D`：金粒 + 分割徽章(不消耗) + 钻石 → 不稳定金属粒（安全路线），9 粒 → 稳定锭；
 * - 5 件工具的配方见 [Unstable]。
 *
 * 注意：Bukkit 的 dummy 配方必须用「材质通配」匹配徽章槽位（`MaterialChoice(PAPER)`），
 * 否则 `ExactChoice` 只认识未激活模板，已激活 / 伪逆徽章（PDC 不同）根本触发不了合成事件；
 * Rebar 层的 [CraftingRecipeShape] 仍用 `ItemChoice.addFuzzy` 做真实的 Rebar 物品匹配。
 */
object UnstableRecipes {

    const val METAL_RECIPE = "sigil_metal"
    const val NUGGET_RECIPE = "sigil_nugget"

    fun initialize() {
        val sigil = sigilChoice() ?: return
        registerSigilMetalRecipes(sigil)
    }

    private fun sigilChoice(): ItemChoice? {
        val schema = RebarRegistry.ITEMS[VmuKeys.DIVISION_SIGIL] ?: return null
        return ItemChoice.builder().addFuzzy(ItemTypeWrapper(schema)).build()
    }

    private fun vanilla(material: Material): ItemChoice =
        ItemChoice.builder().addExact(ItemTypeWrapper.Vanilla(material)).build()

    private fun registerSigilMetalRecipes(sigil: ItemChoice) {
        val ingot = RebarRegistry.ITEMS[VmuKeys.UNSTABLE_INGOT]?.createNewItemStack() ?: return
        val nugget = RebarRegistry.ITEMS[VmuKeys.UNSTABLE_NUGGET]?.createNewItemStack() ?: return

        // 铁锭 / 钻石固定，中间为不消耗的分割徽章；结果由监听器按徽章状态重算。
        addShaped(
            UnstableRecipes.METAL_RECIPE,
            ingot,
            CraftingRecipeShape.of(
                mutableMapOf<Char, ItemChoice?>(
                    'I' to vanilla(Material.IRON_INGOT),
                    'S' to sigil,
                    'D' to vanilla(Material.DIAMOND),
                ),
                mutableListOf("I", "S", "D"),
            ),
        )
        addShaped(
            NUGGET_RECIPE,
            nugget,
            CraftingRecipeShape.of(
                mutableMapOf<Char, ItemChoice?>(
                    'G' to vanilla(Material.GOLD_NUGGET),
                    'S' to sigil,
                    'D' to vanilla(Material.DIAMOND),
                ),
                mutableListOf("G", "S", "D"),
            ),
        )
    }

    private fun addShaped(
        name: String,
        result: ItemStack,
        shape: CraftingRecipeShape,
    ) {
        val key = recipeKey(name)
        val bukkit = ShapedRecipe(key, result).apply {
            shape(*shape.pattern.toTypedArray())
            for ((char, choice) in shape.key) {
                val ingredient: RecipeChoice = if (char == 'S') {
                    RecipeChoice.MaterialChoice(Material.PAPER)
                } else {
                    RecipeChoice.MaterialChoice(
                        choice.representativeItems.map { it.type }.distinct()
                    )
                }
                setIngredient(char, ingredient)
            }
        }
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "unstable_metal",
                key = key,
                bukkitRecipe = bukkit,
            )
        )
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VmuKeys.DIVISION_SIGIL.namespace, "crafting/$name")
}

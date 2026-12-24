package io.github.verymanyutilites.unstable

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilites.VmuKeys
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
 * - `X / S / B`：任意物品 + 分割徽章 + 书/附魔书 → 祛除附魔后的物品（动态结果，不依赖 Bukkit 配方匹配）；
 * - 5 件工具的配方见 [Unstable]。
 *
 * 注意：Bukkit 的 dummy 配方必须用「材质通配」匹配徽章槽位（`MaterialChoice(PAPER)`），
 * 否则 `ExactChoice` 只认识未激活模板，已激活 / 伪逆徽章（PDC 不同）根本触发不了合成事件；
 * Rebar 层的 [CraftingRecipeShape] 仍用 `ItemChoice.addFuzzy` 做真实的 Rebar 物品匹配。
 */
object UnstableRecipes {

    const val METAL_RECIPE = "sigil_metal"
    const val NUGGET_RECIPE = "sigil_nugget"
    const val DISENCHANT_RECIPE = "sigil_disenchant"

    fun initialize() {
        val sigil = sigilChoice() ?: return
        val sigilStack = RebarRegistry.ITEMS[VmuKeys.DIVISION_SIGIL]?.createNewItemStack() ?: return
        registerSigilMetalRecipes(sigil, sigilStack)
        registerDisenchantRecipe(sigil, sigilStack)
    }

    private fun sigilChoice(): ItemChoice? {
        val schema = RebarRegistry.ITEMS[VmuKeys.DIVISION_SIGIL] ?: return null
        return ItemChoice.builder().addFuzzy(ItemTypeWrapper(schema)).build()
    }

    private fun vanilla(material: Material): ItemChoice =
        ItemChoice.builder().addExact(ItemTypeWrapper.Vanilla(material)).build()

    private fun registerSigilMetalRecipes(sigil: ItemChoice, sigilStack: ItemStack) {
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
            sigilStack,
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
            sigilStack,
        )
    }

    private fun registerDisenchantRecipe(sigil: ItemChoice, sigilStack: ItemStack) {
        val placeholder = RebarRegistry.ITEMS[VmuKeys.UNSTABLE_NUGGET]?.createNewItemStack() ?: return
        // 占位形状：X 列用钻石剑代表任意物品，实际由监听器按矩阵重算结果。
        addShaped(
            DISENCHANT_RECIPE,
            placeholder,
            CraftingRecipeShape.of(
                mutableMapOf<Char, ItemChoice?>(
                    'X' to vanilla(Material.DIAMOND_SWORD),
                    'S' to sigil,
                    'B' to vanilla(Material.BOOK),
                ),
                mutableListOf("X", "S", "B"),
            ),
            sigilStack,
            extraRepresentative = mapOf('X' to Material.DIAMOND_SWORD, 'B' to Material.BOOK),
        )
    }

    private fun addShaped(
        name: String,
        result: ItemStack,
        shape: CraftingRecipeShape,
        sigilStack: ItemStack,
        extraRepresentative: Map<Char, Material> = emptyMap(),
    ) {
        val key = recipeKey(name)
        val bukkit = ShapedRecipe(key, result).apply {
            shape(*shape.pattern.toTypedArray())
            for ((char, choice) in shape.key) {
                val ingredient: RecipeChoice = when {
                    char == 'S' -> RecipeChoice.MaterialChoice(Material.PAPER)
                    extraRepresentative.containsKey(char) ->
                        RecipeChoice.MaterialChoice(extraRepresentative.getValue(char))
                    else -> RecipeChoice.MaterialChoice(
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

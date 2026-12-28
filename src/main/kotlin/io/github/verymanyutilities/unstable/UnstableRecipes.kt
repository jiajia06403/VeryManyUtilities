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
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 分割徽章 / 不稳定金属相关配方。
 *
 * - `I / S / D`：铁锭 + 分割徽章(不消耗) + 钻石 → 不稳定金属锭 / 莫比乌斯锭（动态结果，见 [UnstableRecipeListener]）；
 * - `G / S / D`：金粒 + 分割徽章(不消耗) + 钻石 → 不稳定金属粒（安全路线），9 粒 → 稳定锭；
 * - 5 件工具的配方见 [Unstable]。
 *
 * Rebar 0.48 起 `ShapedRebarRecipe` 自动生成的 Bukkit 配方对非原版 `ItemChoice` 使用
 * `RecipeChoice.predicateChoice`（按 `ItemChoice` 模糊匹配），因此分割徽章槽位可直接匹配
 * 未激活 / 已激活 / 伪逆三种状态，不再需要旧版的 `MaterialChoice(PAPER)` dummy 配方 hack。
 *
 * 原版材料槽位必须用 `addFuzzy`（只校验材质 + 非 Rebar 物品）而不能用 `addExact`：
 * Rebar 会把本配方整条注册成 `PredicateChoice`，而 `addExact` 生成的 `DefaultComponentsPredicate`
 * 要求 `componentsPatch` 为空——铁锭 / 金粒 / 钻石只要带任何组件（改名、LORE，
 * 或经 `ItemStack.serializeAsBytes` 序列化往返取出的物品）原版配方匹配就会直接失败，
 * 导致 `PrepareItemCraftEvent.getRecipe()` 为 null、结果槽为空。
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

    // 只按材质模糊匹配（且排除同材质的 Rebar 物品）；不要改用 addExact，见文件头注释。
    private fun vanilla(material: Material): ItemChoice =
        ItemChoice.builder().addFuzzy(ItemTypeWrapper.Vanilla(material)).build()

    private fun registerSigilMetalRecipes(sigil: ItemChoice) {
        // 铁锭 / 钻石固定，中间为不消耗的分割徽章；结果由监听器按徽章状态重算。
        // 两条配方各自检查产物是否已注册，互不影响。
        RebarRegistry.ITEMS[VmuKeys.UNSTABLE_INGOT]?.createNewItemStack()?.let { ingot ->
            addShaped(
                METAL_RECIPE,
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
        }
        RebarRegistry.ITEMS[VmuKeys.UNSTABLE_NUGGET]?.createNewItemStack()?.let { nugget ->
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
    }

    private fun addShaped(
        name: String,
        result: ItemStack,
        shape: CraftingRecipeShape,
    ) {
        val key = recipeKey(name)
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "unstable_metal",
                key = key,
            )
        )
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VmuKeys.DIVISION_SIGIL.namespace, "crafting/$name")
}

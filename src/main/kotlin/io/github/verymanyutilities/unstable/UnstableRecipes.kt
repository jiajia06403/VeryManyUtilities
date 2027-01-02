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
 * - `I / S / D`：铁锭 + 分割徽章(不消耗) + 钻石 → 不稳定金属锭 / 莫比乌斯锭（动态结果，见 [UnstableRecipeListener]）：
 *   激活徽章产出会爆炸的不稳定金属锭（最大堆叠 1、10 秒倒计时），伪逆徽章产出莫比乌斯锭；
 * - `G / S / D`：金粒 + 分割徽章(不消耗) + 钻石 → 不稳定金属粒（安全路线）；
 * - `NNN / NNN / NNN`：不稳定金属粒 ×9 → 普通不稳定金属锭（稳定：不爆炸、可堆叠 64，
 *   与注册模板同款，见 [NUGGET_TO_INGOT_RECIPE]）。不再是莫比乌斯锭——莫比乌斯锭只能走伪逆徽章路线获取。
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
    const val NUGGET_TO_INGOT_RECIPE = "sigil_nugget_to_ingot"

    fun initialize() {
        registerSigilMetalRecipes()
        registerNuggetToIngotRecipe()
    }

    private fun sigilChoice(): ItemChoice? {
        val schema = RebarRegistry.ITEMS[VmuKeys.DIVISION_SIGIL] ?: return null
        return ItemChoice.builder().addFuzzy(ItemTypeWrapper(schema)).build()
    }

    // 只按材质模糊匹配（且排除同材质的 Rebar 物品）；不要改用 addExact，见文件头注释。
    private fun vanilla(material: Material): ItemChoice =
        ItemChoice.builder().addFuzzy(ItemTypeWrapper.Vanilla(material)).build()

    private fun registerSigilMetalRecipes() {
        val sigil = sigilChoice() ?: return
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

    /**
     * 9 粒不稳定金属粒 → 1 个普通不稳定金属锭（稳定：不爆炸、可堆叠 64）。
     *
     * 与徽章系列配方不同，这是一条完全静态的配方：不经过分割徽章、无动态结果，
     * 因此不会被 [UnstableRecipeListener]（只匹配"徽章在中间列"的 3 行 1 列形状）影响。
     * 产物用 [UnstableMetals.stableIngot]，不带 `fresh` / 到期标记，爆炸管理器不会将其计时或引爆。
     */
    private fun registerNuggetToIngotRecipe() {
        val nuggetSchema = RebarRegistry.ITEMS[VmuKeys.UNSTABLE_NUGGET] ?: return
        // 产物为普通不稳定金属锭：仅在 UNSTABLE_INGOT 已注册时注册本配方（与 MOBIUS_INGOT 无关，
        // 莫比乌斯锭被 enabled.yml 关闭不影响本配方；unstable_ingot 被关闭时跳过，避免产物无效）。
        if (RebarRegistry.ITEMS[VmuKeys.UNSTABLE_INGOT] == null) return
        val nugget = ItemChoice.builder().addFuzzy(ItemTypeWrapper(nuggetSchema)).build()
        addShaped(
            NUGGET_TO_INGOT_RECIPE,
            UnstableMetals.stableIngot(),
            CraftingRecipeShape.of(
                mutableMapOf<Char, ItemChoice?>('N' to nugget),
                mutableListOf("NNN", "NNN", "NNN"),
            ),
        )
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

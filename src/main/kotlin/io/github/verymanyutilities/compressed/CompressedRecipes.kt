package io.github.verymanyutilities.compressed

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.IngredientCalculator
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 压缩方块的升压 / 降压配方（全部为有序配方，注册到 [ShapedRecipeType]）。
 *
 * - 升压 `crafting/compress_<type>_<tier>`：3×3 放 9 个 tier-1 级物品 → 1 个 tier 级物品；
 *   tier 1 的原料是原版材料。
 * - 降压 `crafting/uncompress_<type>_<tier>`：1 个 tier 级物品 → 9 个 tier-1 级物品；
 *   tier 1 降压得到 9 个原版材料。
 *
 * 这里没有用 `ShapedRebarRecipe.fromVanilla`，原因（Rebar 0.48.0 / Paper 26.3 源码）：
 * 1. `fromVanilla` 对 `MaterialChoice` 会生成原版材质的 `ItemChoice`，其自动生成的 Bukkit 配方也用
 *    `MaterialChoice`，会同样匹配到同材质的**压缩物品**（Rebar 物品并不被 `MaterialChoice` 排除）。
 * 2. Rebar 0.48 移除 dummy 配方后，`RecipeListener` 仅在 `inventory.result == null` 时做二次匹配；
 *    若真实配方被原版以更宽松的 `MaterialChoice` 选中并给出了结果，就不会再修正，
 *    会出现「9 个压缩圆石 Lv.1 被判定成 tier-1 升压配方」的错误结果。
 *
 * 因此这里仍直接用 Rebar 的 `ShapedRebarRecipe` + `ItemChoice` 构造配方，并自行传入一份所有原料都用
 * `RecipeChoice.exactChoice` 的 Bukkit 配方：真实配方只匹配确切的物品（原版物品为默认组件，
 * Rebar 物品按模板精确匹配），Rebar 侧仍由 `ItemChoice` 精确判定。
 */
internal object CompressedRecipes {

    private const val SLOT = 'A'
    private val COMPRESS_PATTERN = listOf("AAA", "AAA", "AAA")
    private val UNCOMPRESS_PATTERN = listOf("A")

    /**
     * 指南原料计算的截断等级（见 [register] 末尾的说明）。
     * 取 5 时：1~4 级完整展开到原版材料（最多 9^4 = 6561 次递归），
     * 5 级本身显示为自己，6~8 级以「N × 5 级」显示（9 / 81 / 729）。
     */
    private const val GUIDE_BASE_TIER = 5

    /** 配方的唯一原料：原版材料，或某个已注册的压缩物品。 */
    private sealed interface Ingredient {
        data class Vanilla(val material: Material) : Ingredient
        data class Compressed(val schema: RebarItemSchema) : Ingredient
    }

    fun register() {
        for (type in CompressedType.entries) {
            for (tier in CompressedBlocks.TIERS) {
                registerCompress(type, tier)
                registerUncompress(type, tier)
            }
        }

        // Rebar 0.48 的 IngredientCalculator 展开原料时不做记忆化，9 个相同原料各递归一次：
        // 压缩链每级 ×9，计算 8 级压缩方块要展开 9^8 ≈ 4300 万次，指南一打开就把服务端线程卡死。
        // 把第 GUIDE_BASE_TIER 级登记为「基础原料」，让指南的原料计算到此为止，代价是该级
        // 自己的原料页显示自身（配方页仍正常显示 9 × 上一级 → 本级的合成表）。
        for (type in CompressedType.entries) {
            RebarRegistry.ITEMS[type.key(GUIDE_BASE_TIER)]?.createNewItemStack()?.let {
                IngredientCalculator.addBaseIngredient(it)
            }
        }
    }

    /** 9 × (tier-1 级物品) → 1 × tier 级物品。 */
    private fun registerCompress(type: CompressedType, tier: Int) {
        val result = RebarRegistry.ITEMS[type.key(tier)]?.createNewItemStack() ?: return
        val input = if (tier == 1) {
            Ingredient.Vanilla(type.base)
        } else {
            compressedIngredient(type.key(tier - 1)) ?: return
        }
        shaped("compress_${type.id}_$tier", result, COMPRESS_PATTERN, input)
    }

    /** 1 × tier 级物品 → 9 × (tier-1 级物品)。 */
    private fun registerUncompress(type: CompressedType, tier: Int) {
        val result = if (tier == 1) {
            ItemStack.of(type.base, 9)
        } else {
            RebarRegistry.ITEMS[type.key(tier - 1)]?.createNewItemStack(9) ?: return
        }
        val input = compressedIngredient(type.key(tier)) ?: return
        shaped("uncompress_${type.id}_$tier", result, UNCOMPRESS_PATTERN, input)
    }

    private fun compressedIngredient(key: NamespacedKey): Ingredient.Compressed? =
        RebarRegistry.ITEMS[key]?.let { Ingredient.Compressed(it) }

    private fun shaped(
        name: String,
        result: ItemStack,
        pattern: List<String>,
        input: Ingredient,
    ) {
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")

        val choices = mutableMapOf<Char, ItemChoice?>(SLOT to input.toItemChoice())
        val shape = CraftingRecipeShape.of(choices, pattern.toMutableList())

        // 真实 Bukkit 配方：原料全部 ExactChoice，避免用 MaterialChoice 误匹配到同材质的压缩物品。
        val bukkitRecipe = ShapedRecipe(key, result).apply {
            shape(*pattern.toTypedArray())
            setIngredient(SLOT, RecipeChoice.exactChoice(input.toExactStack()))
        }

        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.of(result),
                category = CraftingBookCategory.MISC,
                group = "",
                key = key,
                bukkitRecipe = bukkitRecipe,
            )
        )
    }

    /** Rebar 配方匹配用：原版材料只匹配真正的原版物品（不匹配 Rebar 物品），压缩物品按 schema 精确匹配。 */
    private fun Ingredient.toItemChoice(): ItemChoice = when (this) {
        is Ingredient.Vanilla -> ItemChoice.fuzzy(ItemTypeWrapper(material))
        is Ingredient.Compressed -> ItemChoice.fuzzy(ItemTypeWrapper(schema))
    }

    /** Bukkit 配方匹配用：单个具体物品，原版物品为默认组件的普通物品。 */
    private fun Ingredient.toExactStack(): ItemStack = when (this) {
        is Ingredient.Vanilla -> ItemStack.of(material)
        is Ingredient.Compressed -> schema.createNewItemStack()
    }
}

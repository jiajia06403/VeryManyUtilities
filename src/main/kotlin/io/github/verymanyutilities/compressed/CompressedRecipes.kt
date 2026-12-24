package io.github.verymanyutilities.compressed

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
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
 * 这里没有用 `ShapedRebarRecipe.fromVanilla`，原因有两点（均已在 Rebar 0.47.0 / Paper 26.3 源码验证）：
 * 1. `fromVanilla` 只接受 `MaterialChoice` / `ExactChoice`，且对原版材质会退化成 `MaterialChoice`
 *    的 `ItemChoice`；其生成的 Bukkit 配方也用 `MaterialChoice`，会同样匹配到同材质的**压缩物品**
 *    （Rebar 物品并不被 `MaterialChoice` 排除）。
 * 2. Paper 的 `RecipeManager.getRecipeFor` 在选择配方时优先「运行时添加」的配方、且多个匹配时取最后一个；
 *    Rebar 只对 dummy 配方做二次匹配修正，真实配方若被原版以更宽松的 `MaterialChoice` 选中，
 *    就会出现「9 个压缩圆石 Lv.1 被判定成 tier-1 升压配方」的错误结果。
 *
 * 因此这里直接用 Rebar 的 `ShapedRebarRecipe` + `ItemChoice` 构造配方，并传入一个所有原料都用
 * `RecipeChoice.exactChoice` 的 Bukkit 配方：真实配方只匹配确切的物品（原版物品仍是默认组件，
 * Rebar 物品按 key 精确匹配），而 Rebar 的 dummy 配方（`MaterialChoice`）只负责让原版先匹配上，
 * 再由 Rebar 的监听器按 `ItemChoice` 精确判定。
 */
internal object CompressedRecipes {

    private const val SLOT = 'A'
    private val COMPRESS_PATTERN = listOf("AAA", "AAA", "AAA")
    private val UNCOMPRESS_PATTERN = listOf("A")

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

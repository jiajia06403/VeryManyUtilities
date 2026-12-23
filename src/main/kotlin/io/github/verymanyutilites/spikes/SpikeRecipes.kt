package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilites.VeryManyUtilitesAddon
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 锥刺配方，复刻 ExU2 `BlockSpike.SpikeType.addRecipes`：
 * 3 把对应材质的剑 + 3 个材料 + 1 个块 → 4 个锥刺，形状 `" S " / "SIS" / "IBI"`。
 *
 * 与压缩方块配方同理，这里同时准备两份匹配规则：
 * - Rebar 侧用 [ItemChoice]：原版材质只匹配真正的原版物品（不匹配同材质的 Rebar 物品），
 *   标签原料展开成具体材质列表，Rebar 物品按 schema 精确匹配；
 * - Bukkit 侧全部用 [RecipeChoice.exactChoice] 或标签匹配，避免 `MaterialChoice`
 *   把「压缩圆石」当成普通圆石、把压缩方块当成普通方块。
 *
 * 木锥刺的剑在 26.3 已合并为单一物品 `minecraft:wooden_sword`，木板 / 原木则用标签匹配，
 * 与 ExU2 的「任意木剑 + 任意木板 + 任意原木」一致。
 */
internal object SpikeRecipes {

    private const val SLOT_SWORD = 'S'
    private const val SLOT_INGOT = 'I'
    private const val SLOT_BLOCK = 'B'

    private val PATTERN = listOf(" S ", "SIS", "IBI")

    fun register() {
        for (type in SpikeType.entries) {
            if (!type.craftable) continue
            registerSpike(type)
        }
    }

    private fun registerSpike(type: SpikeType) {
        val result = RebarRegistry.ITEMS[type.key]?.createNewItemStack(4) ?: return
        val sword = type.recipeSword ?: return
        val ingot = type.recipeIngot ?: return
        val block = type.recipeBlock ?: return

        val ingredients = mapOf(
            SLOT_SWORD to sword,
            SLOT_INGOT to ingot,
            SLOT_BLOCK to block,
        )

        val key = NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/spike_${type.id}")

        val choices = mutableMapOf<Char, ItemChoice?>()
        ingredients.forEach { (slot, ingredient) -> choices[slot] = ingredient.toItemChoice() }
        val shape = CraftingRecipeShape.of(choices, PATTERN.toMutableList())

        val bukkitRecipe = ShapedRecipe(key, result).apply {
            shape(*PATTERN.toTypedArray())
            ingredients.forEach { (slot, ingredient) -> setIngredient(slot, ingredient.toRecipeChoice()) }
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

    /** Rebar 配方匹配用：原版材质 / 标签匹配原版物品，Rebar 物品按 schema 精确匹配。 */
    private fun SpikeIngredient.toItemChoice(): ItemChoice = when (this) {
        is SpikeIngredient.Vanilla -> ItemChoice.fuzzy(ItemTypeWrapper(material))
        is SpikeIngredient.Tagged -> ItemChoice.builder().apply {
            tag.values.forEach { addFuzzy(ItemTypeWrapper(it)) }
        }.build()

        is SpikeIngredient.Rebar -> ItemChoice.fuzzy(ItemTypeWrapper(requireSchema()))
    }

    /** Bukkit 配方匹配用：单个具体物品；标签原料用标签匹配（压缩圆石等 Rebar 物品不会被误配）。 */
    private fun SpikeIngredient.toRecipeChoice(): RecipeChoice = when (this) {
        is SpikeIngredient.Vanilla -> RecipeChoice.exactChoice(ItemStack.of(material))
        is SpikeIngredient.Tagged -> RecipeChoice.MaterialChoice(tag.values.toList())
        is SpikeIngredient.Rebar -> RecipeChoice.exactChoice(requireSchema().createNewItemStack())
    }

    private fun SpikeIngredient.Rebar.requireSchema(): RebarItemSchema =
        requireNotNull(RebarRegistry.ITEMS[key]) { "未注册的 Rebar 物品: $key" }

    /** 供调试 / 文档使用的材质列表（标签原料展开）。 */
    internal fun materialsOf(ingredient: SpikeIngredient): List<Material> = when (ingredient) {
        is SpikeIngredient.Vanilla -> listOf(ingredient.material)
        is SpikeIngredient.Tagged -> ingredient.tag.values.toList()
        is SpikeIngredient.Rebar -> emptyList()
    }
}

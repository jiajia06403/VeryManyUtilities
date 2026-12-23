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
 * 石锥刺的 `B` 是 Rebar 物品「压缩圆石」（质量与圆石相同，普通 MaterialChoice 会误匹配），
 * 因此与压缩方块配方一样使用 Rebar 的 `ItemChoice` 精确匹配，并让 Bukkit 配方全部使用
 * `RecipeChoice.exactChoice`（原版材料只匹配真正的原版物品，Rebar 物品按 key 精确匹配）。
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

        val resolved = listOf(SLOT_SWORD to sword, SLOT_INGOT to ingot, SLOT_BLOCK to block)
            .associate { (slot, ingredient) -> slot to (ingredient.resolve() ?: return) }

        val key = NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/spike_${type.id}")
        val choices = resolved.mapValues { (_, ingredient) -> ingredient.toItemChoice() }
        val shape = CraftingRecipeShape.of(choices, PATTERN.toMutableList())

        val bukkitRecipe = ShapedRecipe(key, result).apply {
            shape(*PATTERN.toTypedArray())
            resolved.forEach { (slot, ingredient) ->
                setIngredient(slot, RecipeChoice.exactChoice(ingredient.exactStack()))
            }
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

    /** 解析后的配方原料。 */
    private sealed interface ResolvedIngredient {
        data class Vanilla(val material: Material) : ResolvedIngredient
        data class Rebar(val schema: RebarItemSchema) : ResolvedIngredient
    }

    private fun SpikeIngredient.resolve(): ResolvedIngredient? = when (this) {
        is SpikeIngredient.Vanilla -> ResolvedIngredient.Vanilla(material)
        is SpikeIngredient.Rebar -> RebarRegistry.ITEMS[key]?.let { ResolvedIngredient.Rebar(it) }
    }

    /** Rebar 配方匹配：原版材质不匹配 Rebar 物品，Rebar 物品按其 schema 精确匹配。 */
    private fun ResolvedIngredient.toItemChoice(): ItemChoice = when (this) {
        is ResolvedIngredient.Vanilla -> ItemChoice.fuzzy(ItemTypeWrapper(material))
        is ResolvedIngredient.Rebar -> ItemChoice.fuzzy(ItemTypeWrapper(schema))
    }

    /** Bukkit 配方匹配：单个具体物品，避免 MaterialChoice 造成同材质误判。 */
    private fun ResolvedIngredient.exactStack(): ItemStack = when (this) {
        is ResolvedIngredient.Vanilla -> ItemStack.of(material)
        is ResolvedIngredient.Rebar -> schema.createNewItemStack()
    }
}

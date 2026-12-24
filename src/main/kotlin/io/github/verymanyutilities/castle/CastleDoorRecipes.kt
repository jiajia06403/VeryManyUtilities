package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 城堡门相关配方：
 * - 铁锭 ×8（框形）→ 城堡门框架；
 * - 城堡门框架 + 任意完整方块 → `<方块名>城堡门`；
 * - 单独放入已填充的城堡门 → 拆出内部方块并退回框架。
 *
 * 后两条为动态结果配方，产物与旧方块返还由 [CastleDoorRecipeListener] 按矩阵实际物品计算；
 * 这里只注册「框架 + 任意完整方块」的宽匹配原料与占位产物。
 */
object CastleDoorRecipes {

    const val FILL_RECIPE = "castle_door_fill"
    const val UNFILL_RECIPE = "castle_door_unfill"

    private const val FRAME_RECIPE = "castle_door_frame"
    private const val VARIANTS_GROUP = "castle_door_variants"

    fun initialize() {
        registerFrameRecipe()
        registerFillAndUnfillRecipes()
    }

    /** 8 个铁锭围成框架 → 城堡门框架。 */
    private fun registerFrameRecipe() {
        val frame = CastleDoorVariants.frameStack() ?: return
        val recipe = ShapedRecipe(recipeKey(FRAME_RECIPE), frame)
            .shape("III", "I I", "III")
            .setIngredient('I', Material.IRON_INGOT)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun registerFillAndUnfillRecipes() {
        val doorChoice = CastleDoorVariants.anyDoorChoice() ?: return
        val frame = CastleDoorVariants.frameStack() ?: return
        val placeholder = CastleDoorVariants.stack(Material.QUARTZ_BLOCK) ?: return

        // 填入 / 换方块：任意城堡门 + 任意完整方块（占位结果由监听器重算）。
        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                listOf(doorChoice, CastleDoorVariants.anyFullCubeChoice()),
                FluidOrItem.Item(placeholder),
                CraftingBookCategory.MISC,
                VARIANTS_GROUP,
                recipeKey(FILL_RECIPE),
            )
        )

        // 拆出方块：单独放入城堡门（占位结果由监听器重算，空框架时结果置空）。
        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                listOf(doorChoice),
                FluidOrItem.Item(frame),
                CraftingBookCategory.MISC,
                VARIANTS_GROUP,
                recipeKey(UNFILL_RECIPE),
            )
        )
    }

    /** 配方 key 与 [VmuRecipes] 一致，统一放在 `crafting/` 下。 */
    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VmuKeys.CASTLE_DOOR_FRAME.namespace, "crafting/$name")
}

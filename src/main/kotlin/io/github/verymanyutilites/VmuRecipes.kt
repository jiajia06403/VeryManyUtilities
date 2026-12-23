package io.github.verymanyutilites

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

object VmuRecipes {

    fun initialize() {
        registerAngelBlock()
        registerSoundMuffler()
        registerWateringCan()
        registerReinforcedWateringCan()
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/$name")

    /** 用原版材质注册有序配方的快捷方法（产物来自 Rebar 注册表）。 */
    private fun shaped(
        name: String,
        resultKey: NamespacedKey,
        vararg rows: String,
        ingredients: Map<Char, Material>,
    ) {
        val result = RebarRegistry.ITEMS[resultKey]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey(name), result)
            .shape(*rows)
        ingredients.forEach { (char, material) -> recipe.setIngredient(char, material) }
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    /** 金锭 ×1 + 羽毛 ×2 + 黑曜石 ×1 → 天使方块。 */
    private fun registerAngelBlock() {
        shaped(
            "angel_block",
            VmuKeys.ANGEL_BLOCK,
            " F ",
            "FOF",
            " G ",
            ingredients = mapOf(
                'F' to Material.FEATHER,
                'O' to Material.OBSIDIAN,
                'G' to Material.GOLD_INGOT,
            ),
        )
    }

    /** 白色羊毛 ×8 + 音符盒 ×1 → 消音器。 */
    private fun registerSoundMuffler() {
        shaped(
            "sound_muffler",
            VmuKeys.SOUND_MUFFLER,
            "WWW",
            "WNW",
            "WWW",
            ingredients = mapOf(
                'W' to Material.WHITE_WOOL,
                'N' to Material.NOTE_BLOCK,
            ),
        )
    }

    /** 铁锭 ×4 + 骨粉 ×1 + 碗 ×1 → 洒水壶。 */
    private fun registerWateringCan() {
        shaped(
            "watering_can",
            VmuKeys.WATERING_CAN,
            "I I",
            "BM ",
            "I I",
            ingredients = mapOf(
                'I' to Material.IRON_INGOT,
                'M' to Material.BONE_MEAL,
                'B' to Material.BOWL,
            ),
        )
    }

    /**
     * 洒水壶 + 金锭 ×4 + 钻石 ×1 → 强化洒水壶。
     *
     * 洒水壶带 PDC（水量），不能用原版 ExactChoice 匹配；改用 Rebar 的 [ItemChoice] 按物品类型模糊匹配，
     * 任意水量的洒水壶都能作为原料。
     */
    private fun registerReinforcedWateringCan() {
        val result = RebarRegistry.ITEMS[VmuKeys.WATERING_CAN_REINFORCED]?.createNewItemStack() ?: return
        val canSchema = RebarRegistry.ITEMS[VmuKeys.WATERING_CAN] ?: return

        val ingredients = mutableMapOf<Char, ItemChoice?>(
            'G' to materialChoice(Material.GOLD_INGOT),
            'C' to ItemChoice.builder().addFuzzy(ItemTypeWrapper(canSchema)).build(),
            'D' to materialChoice(Material.DIAMOND),
        )
        val shape = CraftingRecipeShape.of(
            ingredients,
            mutableListOf(" G ", "GCG", " D "),
        )
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape,
                FluidOrItem.Item(result),
                CraftingBookCategory.MISC,
                "",
                recipeKey("watering_can_reinforced"),
            )
        )
    }

    /** 按原版材质匹配的原料选择器（排除 Rebar 同名物品）。 */
    private fun materialChoice(material: Material): ItemChoice =
        ItemChoice.builder().addFuzzy(ItemTypeWrapper(material)).build()
}

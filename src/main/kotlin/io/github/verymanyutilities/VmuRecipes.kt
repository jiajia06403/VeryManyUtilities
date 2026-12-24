package io.github.verymanyutilities

import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.RecipeChoice
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.potion.PotionType

object VmuRecipes {

    fun initialize() {
        registerAngelBlock()
        registerSoundMuffler()
        registerRainMuffler()
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")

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

    /** 白色羊毛 ×8 + 水桶 ×1 → 雨声消音器。 */
    private fun registerRainMuffler() {
        shaped(
            "rain_muffler",
            VmuKeys.RAIN_MUFFLER,
            "WWW",
            "WBW",
            "WWW",
            ingredients = mapOf(
                'W' to Material.WHITE_WOOL,
                'B' to Material.WATER_BUCKET,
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

    /** 同 [shaped]，但原料用 [RecipeChoice]（支持药水/标签等非单一材质）。 */
    private fun shapedChoices(
        name: String,
        resultKey: NamespacedKey,
        vararg rows: String,
        ingredients: Map<Char, RecipeChoice>,
    ) {
        val result = RebarRegistry.ITEMS[resultKey]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey(name), result)
            .shape(*rows)
        ingredients.forEach { (char, choice) -> recipe.setIngredient(char, choice) }
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun potion(type: PotionType): ItemStack =
        ItemStack.of(Material.POTION).apply {
            editMeta { (it as PotionMeta).setBasePotionType(type) }
        }

    /**
     * 卓越火炬：对应 ExU 的 QED 配方。
     * 由 [io.github.verymanyutilities.torch.MagnumTorch] 在物品注册后调用。
     *
     * 形状 `"RDH" / "GLG" / "GLG"`：
     * 再生药水 ×1 + 钻石 ×1 + 治疗药水 ×1 + 金锭 ×4 + 任意原木 ×2 → 卓越火炬 ×1。
     */
    internal fun registerMagnumTorch() {
        shapedChoices(
            "magnum_torch",
            VmuKeys.MAGNUM_TORCH,
            "RDH",
            "GLG",
            "GLG",
            ingredients = mapOf(
                'R' to RecipeChoice.exactChoice(potion(PotionType.REGENERATION)),
                'D' to RecipeChoice.exactChoice(ItemStack.of(Material.DIAMOND)),
                'H' to RecipeChoice.exactChoice(potion(PotionType.HEALING)),
                'G' to RecipeChoice.exactChoice(ItemStack.of(Material.GOLD_INGOT)),
                'L' to RecipeChoice.MaterialChoice(Tag.LOGS.values.toList()),
            ),
        )
    }
}

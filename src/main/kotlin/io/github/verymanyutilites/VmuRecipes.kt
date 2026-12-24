package io.github.verymanyutilites

import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

object VmuRecipes {

    fun initialize() {
        registerAngelBlock()
        registerSoundMuffler()
        registerRainMuffler()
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

    /**
     * 卓越火炬：以原版材料象征映射 ExU 的 QED 配方（药水 → 金苹果、奢华吊顶灯 → 萤石/信标）。
     *
     * 形状 `"RGR" / "GGG" / "OLO"`：
     * 金苹果 ×2 + 萤石 ×4 + 信标 ×1 + 橡木原木 ×2 → 卓越火炬 ×1。
     */
    /** 由 [io.github.verymanyutilites.torch.MagnumTorch] 在物品注册后调用。 */
    internal fun registerMagnumTorch() {
        shaped(
            "magnum_torch",
            VmuKeys.MAGNUM_TORCH,
            "RGR",
            "GGG",
            "OLO",
            ingredients = mapOf(
                'R' to Material.GOLDEN_APPLE,
                'G' to Material.GLOWSTONE,
                'O' to Material.OAK_LOG,
                'L' to Material.BEACON,
            ),
        )
    }
}

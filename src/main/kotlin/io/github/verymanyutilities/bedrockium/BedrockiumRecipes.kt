package io.github.verymanyutilities.bedrockium

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 基岩 / 基岩锭相关配方（全部为有序配方，沿用 ExU 1.7.10 原版合成表）：
 * - `B`：基岩 ×1 → 基岩锭 ×4；
 * - `TQT / QDQ / TQT`：四角三重压缩圆石 ×4 + 四边四重压缩圆石 ×4 + 钻石块 → 基岩锭 ×1；
 * - `III / III / III`：基岩锭 ×9 → 基岩块 ×1；
 * - `B`：基岩块 ×1 → 基岩锭 ×9。
 *
 * 产物与原料缺失（对应物品被 `enabled.yml` 禁用）时跳过该条配方。
 * 原版材料（钻石块）只用 `addFuzzy` 模糊匹配材质；压缩方块 / 基岩类物品按 Rebar schema 匹配。
 */
internal object BedrockiumRecipes {

    fun register() {
        registerFromBedrock()
        registerFromCompressedCobblestone()
        registerBlockRecipes()
    }

    /** 基岩 ×1 → 基岩锭 ×4。 */
    private fun registerFromBedrock() {
        val result = RebarRegistry.ITEMS[VmuKeys.BEDROCKIUM_INGOT]?.createNewItemStack(4) ?: return
        val bedrock = itemChoice(VmuKeys.BEDROCK) ?: return
        addShaped("bedrockium_from_bedrock", result, listOf("B"), mapOf('B' to bedrock))
    }

    /** 三重 ×4 + 四重 ×4 + 钻石块 → 基岩锭 ×1。 */
    private fun registerFromCompressedCobblestone() {
        val result = RebarRegistry.ITEMS[VmuKeys.BEDROCKIUM_INGOT]?.createNewItemStack() ?: return
        val triple = itemChoice(VmuKeys.compressed("cobblestone", 3)) ?: return
        val quadruple = itemChoice(VmuKeys.compressed("cobblestone", 4)) ?: return
        val diamondBlock = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper.Vanilla(Material.DIAMOND_BLOCK))
            .build()
        addShaped(
            "bedrockium_from_compressed_cobblestone",
            result,
            listOf("TQT", "QDQ", "TQT"),
            mapOf('T' to triple, 'Q' to quadruple, 'D' to diamondBlock),
        )
    }

    /** 基岩锭 ×9 → 基岩块 ×1；基岩块 ×1 → 基岩锭 ×9。 */
    private fun registerBlockRecipes() {
        val blockSchema = RebarRegistry.ITEMS[VmuKeys.BEDROCKIUM_BLOCK] ?: return
        val ingotSchema = RebarRegistry.ITEMS[VmuKeys.BEDROCKIUM_INGOT] ?: return
        val block = itemChoice(VmuKeys.BEDROCKIUM_BLOCK) ?: return
        val ingot = itemChoice(VmuKeys.BEDROCKIUM_INGOT) ?: return

        addShaped(
            "bedrockium_block",
            blockSchema.createNewItemStack(),
            listOf("III", "III", "III"),
            mapOf('I' to ingot),
        )
        addShaped(
            "bedrockium_ingot_from_block",
            ingotSchema.createNewItemStack(9),
            listOf("B"),
            mapOf('B' to block),
        )
    }

    private fun itemChoice(key: NamespacedKey): ItemChoice? =
        RebarRegistry.ITEMS[key]?.let { schema ->
            ItemChoice.builder().addFuzzy(ItemTypeWrapper(schema)).build()
        }

    private fun addShaped(
        name: String,
        result: ItemStack,
        pattern: List<String>,
        ingredients: Map<Char, ItemChoice>,
    ) {
        val choices = mutableMapOf<Char, ItemChoice?>().apply { putAll(ingredients) }
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = CraftingRecipeShape.of(choices, pattern.toMutableList()),
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "bedrockium",
                key = NamespacedKey(VmuKeys.BEDROCKIUM.namespace, "crafting/$name"),
            )
        )
    }
}

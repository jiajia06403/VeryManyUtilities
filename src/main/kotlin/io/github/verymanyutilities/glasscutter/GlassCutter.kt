package io.github.verymanyutilities.glasscutter

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 玻璃切割刀 / 末影碎片模块入口（仅注册物品、配方与监听；研究 / 指南由主入口统一登记）。
 *
 * 对齐 ExU2 1.10.2：
 * - 玻璃切割刀配方（有序）：`"  i" / " si" / "i  "`，i = 铁锭 ×3，s = 木棍 ×1；
 * - 末影碎片配方（无序）：末影珍珠 ×1 + 玻璃切割刀（任意耐久）×1 → 末影碎片 ×8；
 *   玻璃切割刀是催化剂不消耗，每次合成耗 1 耐久，耐久耗尽时损坏（见 [GlassCutterListener]）。
 */
object GlassCutter {

    fun initialize() {
        if (VmuEnabled.isEnabled(VmuKeys.GLASS_CUTTER)) {
            RebarItem.register(GlassCutterItem::class.java, GlassCutterItem.newCutter())
        }
        if (VmuEnabled.isEnabled(VmuKeys.ENDER_SHARD)) {
            RebarItem.register(EnderShardItem::class.java, EnderShardItem.newShard())
        }
        registerGlassCutterRecipe()
        registerEnderShardRecipe()
        GlassCutterListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VmuKeys.GLASS_CUTTER.namespace, "crafting/$name")

    /** 玻璃切割刀：铁锭 ×3 + 木棍 ×1，形状 `"  i" / " si" / "i  "`（ExU2 `XU2Entries`）。 */
    private fun registerGlassCutterRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.GLASS_CUTTER]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey("glass_cutter"), result)
            .shape("  i", " si", "i  ")
            .setIngredient('i', Material.IRON_INGOT)
            .setIngredient('s', Material.STICK)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    /**
     * 末影碎片：末影珍珠 ×1 + 玻璃切割刀 ×1（任意耐久）无序合成 → 末影碎片 ×8。
     *
     * 走 Rebar 的无序配方注册，这样配方会登记进 Rebar 配方系统（研究 / 指南配方页可见）；
     * 玻璃切割刀槽位用 `addFuzzy(ItemTypeWrapper(schema))` 只校验物品 key，忽略耐久 / 附魔 / 改名。
     * 催化剂返还与耐久消耗由 [GlassCutterListener] 处理。
     */
    private fun registerEnderShardRecipe() {
        val cutterSchema = RebarRegistry.ITEMS[VmuKeys.GLASS_CUTTER] ?: return
        val result = RebarRegistry.ITEMS[VmuKeys.ENDER_SHARD]?.createNewItemStack()?.apply {
            amount = EnderShardItem.PER_CRAFT
        } ?: return
        val pearl = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper.Vanilla(Material.ENDER_PEARL))
            .build()
        val cutter = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper(cutterSchema))
            .build()
        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                ingredients = listOf(pearl, cutter),
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "",
                key = recipeKey("ender_shard"),
            )
        )
    }
}

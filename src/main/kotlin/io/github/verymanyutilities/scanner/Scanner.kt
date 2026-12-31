package io.github.verymanyutilities.scanner

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapelessRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 扫描仪（Scanner，ExU2 `BlockAdvInteractor.Scanner` / `TileScanner`）模块入口。
 *
 * 物理载体为原版观察者（`Material.OBSERVER`）：正面 = 检测面（`FACING`），背面 = 红石输出面。
 * 行为与方向性输出实现见 [ScannerBlock] 与 [ScannerListener]。
 *
 * 配方（ExU2 1.10.2 `XU2Entries#blockScanner`，无序）：投掷器 ×1 + 红石粉 ×1 + 蜘蛛眼 ×1。
 * 研究与指南由主控统一接入红石分类（redstone）。
 */
object Scanner {

    /** 物品与方块材质必须一致（Rebar 的放置校验）。 */
    private val MATERIAL: Material = Material.OBSERVER

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.SCANNER)) return

        RebarItem.register(
            ScannerItem::class.java,
            ItemStackBuilder.rebar(MATERIAL, VmuKeys.SCANNER).build(),
        ).withBlock(VmuKeys.SCANNER)
        RebarBlock.register(ScannerBlock::class.java, MATERIAL, VmuKeys.SCANNER)

        registerRecipe()
        ScannerListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    /** 无序配方：投掷器 + 红石粉 + 蜘蛛眼 → 扫描仪。 */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.SCANNER]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/scanner")
        val recipe = ShapelessRecipe(key, result).apply {
            category = CraftingBookCategory.REDSTONE
            addIngredient(Material.DROPPER)
            addIngredient(Material.REDSTONE)
            addIngredient(Material.SPIDER_EYE)
        }
        ShapelessRecipeType.addRecipe(ShapelessRebarRecipe.fromVanilla(recipe))
    }
}

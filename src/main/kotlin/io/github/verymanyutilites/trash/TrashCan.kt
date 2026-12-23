package io.github.verymanyutilites.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuGuide
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

/**
 * 垃圾桶模块入口：注册物品、方块、配方、研究分类与指南页。
 *
 * 注册顺序与插件约定一致：物品 → 方块 → 配方 → 研究 → 指南。
 */
object TrashCan {

    /** 物品与方块材质必须一致（Rebar 的放置校验）。 */
    private val MATERIAL: Material = Material.IRON_BLOCK

    fun initialize() {
        RebarItem.register(
            TrashCanItem::class.java,
            ItemStackBuilder.rebar(MATERIAL, VmuKeys.TRASH_CAN).build(),
        ).withBlock(VmuKeys.TRASH_CAN)

        RebarBlock.register(TrashCanBlock::class.java, MATERIAL, VmuKeys.TRASH_CAN)

        registerRecipe()
        registerResearch()
        registerGuide()
    }

    /** 铁锭 ×8 + 漏斗 ×1 → 垃圾桶。 */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.TRASH_CAN]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/trash_can")
        val recipe = ShapedRecipe(key, result)
            .shape(
                "III",
                "IHI",
                "III",
            )
            .setIngredient('I', Material.IRON_INGOT)
            .setIngredient('H', Material.HOPPER)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun registerResearch() {
        VmuResearch.register(
            VmuKeys.LOGISTICS,
            icon = MATERIAL,
            cost = 25,
            unlocks = listOf(VmuKeys.TRASH_CAN),
        )
    }

    private fun registerGuide() {
        val page = SimpleStaticGuidePage(VmuKeys.LOGISTICS)
        RebarRegistry.ITEMS[VmuKeys.TRASH_CAN]?.createNewItemStack()?.let { page.addItem(it) }
        VmuGuide.addCategory(page, VmuKeys.TRASH_CAN, MATERIAL)
    }
}

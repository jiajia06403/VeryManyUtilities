package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuGuide
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

/**
 * 锥刺（复古 ExU Spikes）模块入口：
 * 注册物品、方块、配方、研究分类（defense）与指南页，并启动周期性伤害管理器。
 */
object Spikes {

    private val defensePage = SimpleStaticGuidePage(VmuKeys.DEFENSE)

    fun initialize() {
        registerItemAndBlock()
        registerRecipe()
        registerResearch()
        registerGuide()
        SpikesManager.initialize(VeryManyUtilitesAddon.instance)
    }

    private fun registerItemAndBlock() {
        RebarItem.register(
            SpikesItem::class.java,
            ItemStackBuilder.rebar(Material.POLISHED_BLACKSTONE_SLAB, VmuKeys.SPIKES).build(),
        ).withBlock(VmuKeys.SPIKES)

        RebarBlock.register(SpikesBlock::class.java, Material.POLISHED_BLACKSTONE_SLAB, VmuKeys.SPIKES)
    }

    /** 铁锭 ×4 + 燧石 ×1 + 磨制黑石台阶 ×1 → 锥刺。 */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.SPIKES]?.createNewItemStack() ?: return
        val recipeKey = NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/spikes")
        val recipe = ShapedRecipe(recipeKey, result)
            .shape("I I", "IFI", " S ")
        recipe.setIngredient('I', Material.IRON_INGOT)
        recipe.setIngredient('F', Material.FLINT)
        recipe.setIngredient('S', Material.POLISHED_BLACKSTONE_SLAB)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun registerResearch() {
        VmuResearch.register(
            VmuKeys.DEFENSE,
            Material.POLISHED_BLACKSTONE_SLAB,
            cost = 25,
            unlocks = listOf(VmuKeys.SPIKES),
        )
    }

    private fun registerGuide() {
        RebarRegistry.ITEMS[VmuKeys.SPIKES]?.createNewItemStack()?.let { defensePage.addItem(it) }
        VmuGuide.addCategory(defensePage, VmuKeys.SPIKES, Material.POLISHED_BLACKSTONE_SLAB)
    }
}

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
    private val FLUID_MATERIAL: Material = Material.CYAN_CONCRETE
    private val ENERGY_MATERIAL: Material = Material.REDSTONE_BLOCK

    fun initialize() {
        registerOne(TrashCanItem::class.java, VmuKeys.TRASH_CAN, MATERIAL)
        registerOne(TrashCanFluidItem::class.java, VmuKeys.TRASH_CAN_FLUID, FLUID_MATERIAL)
        registerOne(TrashCanEnergyItem::class.java, VmuKeys.TRASH_CAN_ENERGY, ENERGY_MATERIAL)

        RebarBlock.register(TrashCanBlock::class.java, MATERIAL, VmuKeys.TRASH_CAN)
        RebarBlock.register(TrashCanFluidBlock::class.java, FLUID_MATERIAL, VmuKeys.TRASH_CAN_FLUID)
        RebarBlock.register(TrashCanEnergyBlock::class.java, ENERGY_MATERIAL, VmuKeys.TRASH_CAN_ENERGY)

        registerRecipe()
        registerResearch()
        registerGuide()
    }

    private fun registerOne(itemClass: Class<out RebarItem>, key: NamespacedKey, material: Material) {
        RebarItem.register(itemClass, ItemStackBuilder.rebar(material, key).build()).withBlock(key)
    }

    /** 铁锭 ×8 + 漏斗 ×1 → 垃圾桶；铁锭 ×8 + 水桶 → 垃圾桶(流体)；铁锭 ×8 + 红石块 → 垃圾桶(能量)。 */
    private fun registerRecipe() {
        shapedRecipe("trash_can", VmuKeys.TRASH_CAN, 'H', Material.HOPPER)
        shapedRecipe("trash_can_fluid", VmuKeys.TRASH_CAN_FLUID, 'H', Material.WATER_BUCKET)
        shapedRecipe("trash_can_energy", VmuKeys.TRASH_CAN_ENERGY, 'H', Material.REDSTONE_BLOCK)
    }

    private fun shapedRecipe(name: String, resultKey: NamespacedKey, center: Char, centerMaterial: Material) {
        val result = RebarRegistry.ITEMS[resultKey]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitesAddon.instance, "crafting/$name")
        val recipe = ShapedRecipe(key, result)
            .shape(
                "III",
                "I${center}I",
                "III",
            )
            .setIngredient('I', Material.IRON_INGOT)
            .setIngredient(center, centerMaterial)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun registerResearch() {
        VmuResearch.register(
            VmuKeys.LOGISTICS,
            icon = MATERIAL,
            cost = 25,
            unlocks = listOf(VmuKeys.TRASH_CAN, VmuKeys.TRASH_CAN_FLUID, VmuKeys.TRASH_CAN_ENERGY),
        )
    }

    private fun registerGuide() {
        val page = SimpleStaticGuidePage(VmuKeys.LOGISTICS)
        for (key in listOf(VmuKeys.TRASH_CAN, VmuKeys.TRASH_CAN_FLUID, VmuKeys.TRASH_CAN_ENERGY)) {
            RebarRegistry.ITEMS[key]?.createNewItemStack()?.let { page.addItem(it) }
        }
        VmuGuide.addCategory(page, VmuKeys.TRASH_CAN, MATERIAL)
    }
}

package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe

/**
 * 垃圾桶模块入口：注册物品、方块、配方、研究分类与指南页。
 *
 * 外观（屏障载体 + 双路径呈现，与锥刺 / 卓越火炬同一方案）：
 * - 物理载体统一为 [Material.BARRIER]（物品与方块材质一致满足 Rebar 的放置校验）；
 * - 使用资源包自定义方块贴图的玩家看到 ExU2 原版三段造型模型（桶身 + 略宽的桶沿 + 顶部提手，三种变体以桶沿颜色区分）；
 * - 其余玩家看到 [TrashCanDisplays] 的原版材质回退展示实体（桶身 + 变体颜色桶沿 + 提手），
 *   两套外观的逐玩家互斥切换由 [io.github.verymanyutilities.util.ResourcePackFallbacks] 负责；
 * - 物品外观不受影响：通过 `item_model` 组件回退为原材质模型（铁块 / 青色混凝土 / 红石块），
 *   装了资源包时自动变成对应的桶形图标。
 *
 * 注册顺序与插件约定一致：物品 → 方块 → 配方 → 研究 → 指南。
 */
object TrashCan {

    /** 物理载体材质（物品与方块必须一致，Rebar 的放置校验）：统一为屏障。 */
    private val CARRIER: Material = Material.BARRIER

    /** 物品 `item_model` 回退材质（未装资源包时的物品外观）：铁块 / 青色混凝土 / 红石块。 */
    private val ITEM_MODEL: Material = Material.IRON_BLOCK
    private val ITEM_MODEL_FLUID: Material = Material.CYAN_CONCRETE
    private val ITEM_MODEL_ENERGY: Material = Material.REDSTONE_BLOCK

    fun initialize() {
        registerOne(TrashCanItem::class.java, VmuKeys.TRASH_CAN, ITEM_MODEL) {
            RebarBlock.register(TrashCanBlock::class.java, CARRIER, it)
        }
        registerOne(TrashCanFluidItem::class.java, VmuKeys.TRASH_CAN_FLUID, ITEM_MODEL_FLUID) {
            RebarBlock.register(TrashCanFluidBlock::class.java, CARRIER, it)
        }
        registerOne(TrashCanEnergyItem::class.java, VmuKeys.TRASH_CAN_ENERGY, ITEM_MODEL_ENERGY) {
            RebarBlock.register(TrashCanEnergyBlock::class.java, CARRIER, it)
        }

        registerRecipe()
        registerResearch()
        registerGuide()
    }

    private fun registerOne(
        itemClass: Class<out RebarItem>,
        key: NamespacedKey,
        itemModelMaterial: Material,
        registerBlock: (NamespacedKey) -> Unit,
    ) {
        if (!VmuEnabled.isEnabled(key)) return
        RebarItem.register(
            itemClass,
            ItemStackBuilder.rebar(CARRIER, key)
                .set(DataComponentTypes.ITEM_MODEL, itemModelMaterial.key)
                .build(),
        ).withBlock(key)
        registerBlock(key)
    }

    /** 铁锭 ×8 + 漏斗 ×1 → 垃圾桶；铁锭 ×8 + 水桶 → 垃圾桶(流体)；铁锭 ×8 + 红石块 → 垃圾桶(能量)。 */
    private fun registerRecipe() {
        shapedRecipe("trash_can", VmuKeys.TRASH_CAN, 'H', Material.HOPPER)
        shapedRecipe("trash_can_fluid", VmuKeys.TRASH_CAN_FLUID, 'H', Material.WATER_BUCKET)
        shapedRecipe("trash_can_energy", VmuKeys.TRASH_CAN_ENERGY, 'H', Material.REDSTONE_BLOCK)
    }

    private fun shapedRecipe(name: String, resultKey: NamespacedKey, center: Char, centerMaterial: Material) {
        val result = RebarRegistry.ITEMS[resultKey]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")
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
            icon = ITEM_MODEL,
            cost = 25,
            unlocks = listOf(VmuKeys.TRASH_CAN, VmuKeys.TRASH_CAN_FLUID, VmuKeys.TRASH_CAN_ENERGY),
        )
    }

    private fun registerGuide() {
        for (key in listOf(VmuKeys.TRASH_CAN, VmuKeys.TRASH_CAN_FLUID, VmuKeys.TRASH_CAN_ENERGY)) {
            VmuGuide.addItem(key)
        }
    }
}

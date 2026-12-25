package io.github.verymanyutilities.shears

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 精密剪刀模块入口（仅注册物品、配方与监听；研究 / 指南由主入口统一登记）。
 */
object PrecisionShears {

    fun initialize() {
        registerItem()
        registerRecipe()
        PrecisionShearsListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    private fun registerItem() {
        if (RebarRegistry.ITEMS[VmuKeys.PRECISION_SHEARS] != null) return
        // 基材保持 minecraft:shears：Rebar 只写入物品 key（PDC）、名称 / LORE 与 CustomModelData，
        // 不会替换原版 minecraft:tool 等组件；durability(1024) 仅设置最大耐久 1024、当前损伤 0
        // 与最大堆叠 1。原版剪刀的剪羊毛 / 哞菇、雕刻南瓜、树叶 / 羊毛 / 蜘蛛网等剪切行为全部保留。
        RebarItem.register(
            PrecisionShearsItem::class.java,
            ItemStackBuilder.rebar(Material.SHEARS, VmuKeys.PRECISION_SHEARS)
                .durability(1024)
                .build(),
        )
    }

    private fun registerRecipe() {
        val angel = RebarRegistry.ITEMS[VmuKeys.ANGEL_BLOCK] ?: return
        val unstable = RebarRegistry.ITEMS[VmuKeys.UNSTABLE_INGOT] ?: return
        val result = RebarRegistry.ITEMS[VmuKeys.PRECISION_SHEARS]?.createNewItemStack() ?: return

        // addFuzzy 按 Rebar 物品类型匹配（不比较组件），可兼容不稳定金属锭带
        // UNSTABLE_EXPIRES_AT / UNSTABLE_FRESH 等 PDC 的任意状态。
        val angelChoice = ItemChoice.builder().addFuzzy(ItemTypeWrapper(angel)).build()
        val unstableChoice = ItemChoice.builder().addFuzzy(ItemTypeWrapper(unstable)).build()

        // 2×2 对角：天使方块 ×2 + 不稳定金属锭 ×2。
        val shape = CraftingRecipeShape.of(
            mutableMapOf('A' to angelChoice, 'U' to unstableChoice),
            mutableListOf("AU", "UA"),
        )
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.EQUIPMENT,
                group = "tools",
                key = NamespacedKey(VmuKeys.PRECISION_SHEARS.namespace, "crafting/precision_shears"),
            )
        )
    }
}

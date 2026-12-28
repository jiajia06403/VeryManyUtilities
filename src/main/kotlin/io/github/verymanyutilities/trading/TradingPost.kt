package io.github.verymanyutilities.trading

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
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.event.HandlerList
import org.bukkit.inventory.ShapedRecipe

/**
 * 贸易站（Trading Post，ExU 1.7.10）模块入口：注册物品、方块、配方、研究分类、指南条目与事件监听。
 *
 * 仅支持原版村民：扫描半径内所有有职业的 [org.bukkit.entity.Villager]，不处理其它模组商人。
 */
object TradingPost {

    /** 物品与方块材质必须一致（Rebar 的放置校验）；用绿宝石块作为外观载体。 */
    private val MATERIAL: Material = Material.EMERALD_BLOCK

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.TRADING_POST)) return
        RebarItem.register(
            TradingPostItem::class.java,
            ItemStackBuilder.rebar(MATERIAL, VmuKeys.TRADING_POST).build(),
        ).withBlock(VmuKeys.TRADING_POST)
        RebarBlock.register(TradingPostBlock::class.java, MATERIAL, VmuKeys.TRADING_POST)

        registerRecipe()
        VmuResearch.register(VmuKeys.TRADING, MATERIAL, cost = 25, unlocks = listOf(VmuKeys.TRADING_POST))
        VmuGuide.addItem(VmuKeys.TRADING_POST)
        HandlerList.unregisterAll(TradingPostManager)
        Bukkit.getPluginManager().registerEvents(TradingPostManager, VeryManyUtilitiesAddon.instance)
        TradingPostGui.initialize(VeryManyUtilitiesAddon.instance)
    }

    fun shutdown() {
        HandlerList.unregisterAll(TradingPostManager)
        TradingPostGui.shutdown()
    }

    /**
     * 对应 mcmod 资料中的 ExU 1.7.10 配方 `"OEO" / "OJO" / "BOO"`：
     * 橡木木板 ×6 + 绿宝石块 ×1 + 唱片机 ×1 + 白桦木板 ×1 → 贸易站 ×1。
     */
    private fun registerRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.TRADING_POST]?.createNewItemStack() ?: return
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/trading_post")
        val recipe = ShapedRecipe(key, result)
            .shape("OEO", "OJO", "BOO")
            .setIngredient('O', Material.OAK_PLANKS)
            .setIngredient('E', Material.EMERALD_BLOCK)
            .setIngredient('J', Material.JUKEBOX)
            .setIngredient('B', Material.BIRCH_PLANKS)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }
}

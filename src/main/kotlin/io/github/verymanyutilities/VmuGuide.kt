package io.github.verymanyutilities

import io.github.pylonmc.rebar.content.guide.RebarGuide
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.invui.item.Item

/**
 * 指南：单一根页 `utilities`，所有模块的物品与自定义按钮直接平铺展示
 * （Rebar 的分页页面自动分页），不再按分类拆子页。
 */
object VmuGuide {

    private val page = SimpleStaticGuidePage(VmuKeys.GUIDE_ROOT)

    fun initialize() {
        addItem(VmuKeys.ANGEL_BLOCK)
        addItem(VmuKeys.SOUND_MUFFLER)
        addItem(VmuKeys.RAIN_MUFFLER)

        RebarGuide.rootPage.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.BLACK_WOOL), page)
    }

    fun addItem(key: NamespacedKey) {
        RebarRegistry.ITEMS[key]?.createNewItemStack()?.let(page::addItem)
    }

    fun addButton(button: Item) = page.addButton(button)

    private fun icon(key: NamespacedKey, fallback: Material): ItemStack =
        RebarRegistry.ITEMS[key]?.createNewItemStack() ?: ItemStack.of(fallback)
}

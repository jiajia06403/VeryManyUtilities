package io.github.verymanyutilities

import io.github.pylonmc.rebar.content.guide.RebarGuide
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.invui.item.Item

/**
 * 指南：单一根页 `utilities`，其余模块的物品与自定义按钮直接平铺展示
 * （Rebar 的分页页面自动分页）；需要收敛大量条目的模块（如压缩方块）
 * 通过 [addCategory] 在根页放置分类按钮，条目放进分类子页。
 */
object VmuGuide {

    private val page = SimpleStaticGuidePage(VmuKeys.GUIDE_ROOT)

    fun initialize() {
        addItem(VmuKeys.ANGEL_BLOCK)
        addItem(VmuKeys.SOUND_MUFFLER)
        addItem(VmuKeys.RAIN_MUFFLER)

        RebarGuide.rootPage.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.BLACK_WOOL), page)
    }

    /** 在根页添加分类按钮并返回分类子页，供模块把物品放进该分类。 */
    fun addCategory(key: NamespacedKey, iconKey: NamespacedKey): SimpleStaticGuidePage =
        SimpleStaticGuidePage(key).also { subPage ->
            page.addPage(icon(iconKey, Material.CHEST), subPage)
        }

    fun addItem(key: NamespacedKey, target: SimpleStaticGuidePage = page) {
        RebarRegistry.ITEMS[key]?.createNewItemStack()?.let(target::addItem)
    }

    fun addButton(button: Item) = page.addButton(button)

    private fun icon(key: NamespacedKey, fallback: Material): ItemStack =
        RebarRegistry.ITEMS[key]?.createNewItemStack() ?: ItemStack.of(fallback)
}

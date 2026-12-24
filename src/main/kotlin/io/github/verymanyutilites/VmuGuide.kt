package io.github.verymanyutilites

import io.github.pylonmc.rebar.content.guide.RebarGuide
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack

/**
 * 指南：根页 `utilities` 下按建筑 / 环境 / 压缩方块 / 物流 / 防御 / 诅咒之土 / 城堡门 /
 * 分割徽章与不稳定金属分类展示（与研究分类同名 key）。
 */
object VmuGuide {

    private val root = SimpleStaticGuidePage(VmuKeys.GUIDE_ROOT)
    private val buildingPage = SimpleStaticGuidePage(VmuKeys.BUILDING)
    private val environmentPage = SimpleStaticGuidePage(VmuKeys.ENVIRONMENT)

    /** 防御分类页：锥刺与卓越火炬共用。 */
    val defensePage = SimpleStaticGuidePage(VmuKeys.DEFENSE)

    fun initialize() {
        addItem(buildingPage, VmuKeys.ANGEL_BLOCK)
        addItem(environmentPage, VmuKeys.SOUND_MUFFLER)
        addItem(environmentPage, VmuKeys.RAIN_MUFFLER)

        root.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.BLACK_WOOL), buildingPage)
        root.addPage(icon(VmuKeys.SOUND_MUFFLER, Material.WHITE_WOOL), environmentPage)

        RebarGuide.rootPage.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.BLACK_WOOL), root)
    }

    /** 供各功能模块挂载自己的分类页（位于 `utilities` 根页下）。 */
    fun addCategory(page: SimpleStaticGuidePage, iconKey: NamespacedKey, fallback: Material) {
        root.addPage(icon(iconKey, fallback), page)
    }

    fun addItem(page: SimpleStaticGuidePage, key: NamespacedKey) {
        RebarRegistry.ITEMS[key]?.createNewItemStack()?.let { page.addItem(it) }
    }

    private fun icon(key: NamespacedKey, fallback: Material): ItemStack =
        RebarRegistry.ITEMS[key]?.createNewItemStack() ?: ItemStack.of(fallback)
}

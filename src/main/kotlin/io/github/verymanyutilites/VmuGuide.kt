package io.github.verymanyutilites

import io.github.pylonmc.rebar.content.guide.RebarGuide
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.registry.RebarRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack

/**
 * 指南：根页 `utilities` 下分建筑 / 环境 / 农业三页（与研究分类同名 key）。
 */
object VmuGuide {

    private val root = SimpleStaticGuidePage(VmuKeys.GUIDE_ROOT)
    private val buildingPage = SimpleStaticGuidePage(VmuKeys.BUILDING)
    private val environmentPage = SimpleStaticGuidePage(VmuKeys.ENVIRONMENT)
    private val farmingPage = SimpleStaticGuidePage(VmuKeys.FARMING)

    fun initialize() {
        addItem(buildingPage, VmuKeys.ANGEL_BLOCK)
        addItem(environmentPage, VmuKeys.SOUND_MUFFLER)
        addItem(farmingPage, VmuKeys.WATERING_CAN)
        addItem(farmingPage, VmuKeys.WATERING_CAN_REINFORCED)

        root.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.QUARTZ_BLOCK), buildingPage)
        root.addPage(icon(VmuKeys.SOUND_MUFFLER, Material.NOTE_BLOCK), environmentPage)
        root.addPage(icon(VmuKeys.WATERING_CAN, Material.WATER_BUCKET), farmingPage)

        RebarGuide.rootPage.addPage(icon(VmuKeys.ANGEL_BLOCK, Material.QUARTZ_BLOCK), root)
    }

    private fun addItem(page: SimpleStaticGuidePage, key: NamespacedKey) {
        RebarRegistry.ITEMS[key]?.createNewItemStack()?.let { page.addItem(it) }
    }

    private fun icon(key: NamespacedKey, fallback: Material): ItemStack =
        RebarRegistry.ITEMS[key]?.createNewItemStack() ?: ItemStack.of(fallback)
}

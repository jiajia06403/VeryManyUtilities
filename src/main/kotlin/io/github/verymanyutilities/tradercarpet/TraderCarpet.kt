package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 商人地毯模块入口（移植自 Utilitarian「拒绝推销」的商人地毯与陷阱变体）。
 *
 * 16 种颜色 × 普通 / 陷阱 = 32 个可放置方块，以对应颜色的原版地毯为物理载体；
 * 附近生成的流浪商人会被重定向到地毯上，陷阱变体会将其击杀。
 *
 * 注册顺序：物品 → 方块 → 配方 → 研究 → 指南 → 事件管理器。
 */
object TraderCarpet {

    fun initialize() {
        registerItems()
        registerBlocks()
        TraderCarpetRecipes.register()
        registerResearchAndGuide()
        if (allKeys().any { it in RebarRegistry.ITEMS }) {
            TraderCarpetManager.initialize(VeryManyUtilitiesAddon.instance)
        }
    }

    /** 32 个商人地毯的 key（按颜色、普通/陷阱顺序）。 */
    internal fun allKeys(): List<NamespacedKey> =
        TraderCarpetColor.entries.flatMap { color -> listOf(color.key(false), color.key(true)) }

    /** 按普通 / 陷阱两组控制 16 色开关（`enabled.yml` 中的 `trader_carpet` / `trapped_trader_carpet`）。 */
    private fun isVariantEnabled(trapped: Boolean): Boolean =
        VmuEnabled.isEnabled(
            NamespacedKey(
                VmuKeys.TRADER_CARPETS.namespace,
                if (trapped) "trapped_trader_carpet" else "trader_carpet",
            ),
        )

    private fun registerItems() {
        for (color in TraderCarpetColor.entries) {
            for (trapped in listOf(false, true)) {
                val key = color.key(trapped)
                if (!isVariantEnabled(trapped)) continue
                RebarItem.register(
                    TraderCarpetItem::class.java,
                    ItemStackBuilder.rebar(color.carpet, key).build(),
                ).withBlock(key)
            }
        }
    }

    private fun registerBlocks() {
        for (color in TraderCarpetColor.entries) {
            for (trapped in listOf(false, true)) {
                val key = color.key(trapped)
                if (!isVariantEnabled(trapped)) continue
                if (trapped) {
                    RebarBlock.register(TrappedTraderCarpetBlock::class.java, color.carpet, key)
                } else {
                    RebarBlock.register(TraderCarpetBlock::class.java, color.carpet, key)
                }
            }
        }
    }

    private fun registerResearchAndGuide() {
        val registered = allKeys().filter { it in RebarRegistry.ITEMS }
        if (registered.isEmpty()) return

        VmuResearch.register(
            key = VmuKeys.TRADER_CARPETS,
            icon = Material.WHITE_CARPET,
            cost = 25,
            unlocks = registered,
        )

        val guidePage = VmuGuide.addCategory(VmuKeys.TRADER_CARPETS, registered.first())
        for (key in registered) VmuGuide.addItem(key, guidePage)
    }
}

package io.github.verymanyutilites.castle

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.guide.pages.base.SimpleStaticGuidePage
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuGuide
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 城堡门样式（对应暮色森林的不同颜色变体）。
 *
 * @property id 物品 / 方块 key 的样式后缀：`castle_door_<id>`，同时用于语言 key。
 * @property material 方块与物品材质；Rebar 要求可放置物品与目标方块材质一致。
 */
enum class CastleDoorStyle(
    val id: String,
    val material: Material,
) {
    QUARTZ("quartz", Material.QUARTZ_BLOCK),
    ;

    val key: NamespacedKey
        get() = VmuKeys.castleDoor(id)
}

/**
 * 城堡门模块入口：注册物品、方块、调度管理器、研究与指南页。
 * 按暮色森林原设定暂不提供合成配方。
 */
object CastleDoor {

    fun initialize() {
        registerItemsAndBlocks()
        CastleDoorManager.initialize(VeryManyUtilitesAddon.instance)
        registerResearchAndGuide()
    }

    private fun registerItemsAndBlocks() {
        for (style in CastleDoorStyle.entries) {
            RebarItem.register(
                CastleDoorItem::class.java,
                ItemStackBuilder.rebar(style.material, style.key).build(),
            ).withBlock(style.key)
            RebarBlock.register(CastleDoorBlock::class.java, style.material, style.key)
        }
    }

    private fun registerResearchAndGuide() {
        val registered = CastleDoorStyle.entries.map { it.key }.filter { it in RebarRegistry.ITEMS }
        if (registered.isEmpty()) return

        VmuResearch.register(
            key = VmuKeys.CASTLE,
            icon = CastleDoorStyle.QUARTZ.material,
            cost = 25,
            unlocks = registered,
        )

        val page = SimpleStaticGuidePage(VmuKeys.CASTLE)
        for (key in registered) {
            RebarRegistry.ITEMS[key]?.createNewItemStack()?.let { page.addItem(it) }
        }
        VmuGuide.addCategory(page, registered.first(), CastleDoorStyle.QUARTZ.material)
    }
}

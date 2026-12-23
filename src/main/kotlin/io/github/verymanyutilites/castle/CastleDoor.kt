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

/**
 * 城堡门模块入口：注册框架物品 / 方块、填充配方、监听器、研究与指南页。
 *
 * 框架与任意完整方块合成为「<方块名>城堡门」，单独把「<方块名>城堡门」放入合成格
 * 可拆出内部方块并退回空框架；详见 [CastleDoorRecipes] 与 [CastleDoorRecipeListener]。
 */
object CastleDoor {

    fun initialize() {
        registerItemsAndBlocks()
        CastleDoorManager.initialize(VeryManyUtilitesAddon.instance)
        CastleDoorRecipeListener.initialize(VeryManyUtilitesAddon.instance)
        CastleDoorRecipes.initialize()
        registerResearchAndGuide()
    }

    private fun registerItemsAndBlocks() {
        val frameKey = VmuKeys.CASTLE_DOOR_FRAME
        RebarItem.register(
            CastleDoorItem::class.java,
            ItemStackBuilder.rebar(CastleDoorVariants.FRAME_MATERIAL, frameKey).build(),
        ).withBlock(frameKey)
        RebarBlock.register(CastleDoorBlock::class.java, CastleDoorVariants.FRAME_MATERIAL, frameKey)

        // 旧版石英城堡门仍注册以支持既有存档；无填充 PDC 时按石英块处理，隐藏于指南。
        val legacyKey = CastleDoorVariants.LEGACY_QUARTZ_KEY
        RebarItem.register(
            CastleDoorItem::class.java,
            ItemStackBuilder.rebar(Material.QUARTZ_BLOCK, legacyKey).build(),
        ).withBlock(legacyKey).hideFromGuide()
        RebarBlock.register(CastleDoorBlock::class.java, Material.QUARTZ_BLOCK, legacyKey)
    }

    private fun registerResearchAndGuide() {
        if (VmuKeys.CASTLE_DOOR_FRAME !in RebarRegistry.ITEMS) return

        VmuResearch.register(
            key = VmuKeys.CASTLE,
            icon = CastleDoorVariants.FRAME_MATERIAL,
            cost = 25,
            unlocks = listOf(VmuKeys.CASTLE_DOOR_FRAME),
        )

        val page = SimpleStaticGuidePage(VmuKeys.CASTLE)
        CastleDoorVariants.frameStack()?.let { page.addItem(it) }
        // 展示一个填充示例，便于在指南里直观理解拼接名称与填充玩法。
        CastleDoorVariants.stack(Material.QUARTZ_BLOCK)?.let { page.addItem(it) }
        VmuGuide.addCategory(page, VmuKeys.CASTLE_DOOR_FRAME, CastleDoorVariants.FRAME_MATERIAL)
    }
}

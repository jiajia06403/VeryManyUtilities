package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch

/**
 * 城堡门模块入口：注册框架物品 / 方块、填充配方、监听器、研究与指南页。
 *
 * 框架与任意完整方块合成为「<方块名>城堡门」，单独把「<方块名>城堡门」放入合成格
 * 可拆出内部方块并退回空框架；详见 [CastleDoorRecipes] 与 [CastleDoorRecipeListener]。
 */
object CastleDoor {

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.CASTLE_DOOR_FRAME)) return
        registerItemsAndBlocks()
        CastleDoorManager.initialize(VeryManyUtilitiesAddon.instance)
        CastleDoorRecipeListener.initialize(VeryManyUtilitiesAddon.instance)
        // 完整方块集合基于碰撞箱判定，需要世界已加载；插件 enable 时世界可能尚未创建，
        // 推迟到下一 tick 再注册依赖该集合的配方 / 研究 / 指南，避免退化为 isOccluding
        // 而把玻璃、树叶等透明完整方块排除掉。
        val plugin = VeryManyUtilitiesAddon.instance
        plugin.server.scheduler.runTask(plugin, Runnable {
            CastleDoorRecipes.initialize()
            registerResearchAndGuide()
        })
    }

    private fun registerItemsAndBlocks() {
        val frameKey = VmuKeys.CASTLE_DOOR_FRAME
        // 与 RebarIllumination 的 baseTemplate 一致：注册模板也走 variantize，保证组件与运行时变体一致。
        val base = ItemStackBuilder.rebar(CastleDoorVariants.FRAME_MATERIAL, frameKey).build()
        RebarItem.register(CastleDoorItem::class.java, CastleDoorVariants.baseTemplate(base))
            .withBlock(frameKey)
        RebarBlock.register(CastleDoorBlock::class.java, CastleDoorVariants.FRAME_MATERIAL, frameKey)
    }

    private fun registerResearchAndGuide() {
        if (VmuKeys.CASTLE_DOOR_FRAME !in RebarRegistry.ITEMS) return

        VmuResearch.register(
            key = VmuKeys.CASTLE,
            icon = CastleDoorVariants.FRAME_MATERIAL,
            cost = 25,
            unlocks = listOf(VmuKeys.CASTLE_DOOR_FRAME),
        )

        // 指南只展示空框架；取物用自定义按钮，避免 Rebar 的 ItemButton 退回注册模板。
        CastleDoorVariants.frameStack()?.let { VmuGuide.addButton(CastleDoorVariantButton(it)) }
    }
}

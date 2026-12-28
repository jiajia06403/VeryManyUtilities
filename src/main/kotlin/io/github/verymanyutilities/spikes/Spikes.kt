package io.github.verymanyutilities.spikes

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Material

/**
 * 锥刺（ExU2 Spikes）模块入口：
 * 注册 6 种锥刺（木 / 石 / 铁 / 金 / 钻石 / 创造）的物品与方块、合成配方、
 * 研究分类（defense）与指南页，并启动周期性伤害管理器。
 */
object Spikes {

    fun initialize() {
        registerItemsAndBlocks()
        SpikeRecipes.register()
        registerResearch()
        registerGuide()
        if (SpikeType.entries.any { VmuEnabled.isEnabled(it.key) }) {
            SpikesManager.initialize(VeryManyUtilitiesAddon.instance)
        }
    }

    /**
     * 所有锥刺共用不可见的 [Material.BARRIER] 作为物理方块（不可见、可在任意面放置、可被挖掘），
     * 物品图标通过 `item_model` 组件覆盖为对应材质的方块模型；模型完全由展示实体实现。
     * 物品必须先于同 key 的方块注册（方块 schema 在注册时取同 key 物品作为默认掉落）。
     */
    private fun registerItemsAndBlocks() {
        for (type in SpikeType.entries) {
            if (!VmuEnabled.isEnabled(type.key)) continue
            RebarItem.register(
                SpikesItem::class.java,
                ItemStackBuilder.rebar(Material.BARRIER, type.key)
                    .set(DataComponentTypes.ITEM_MODEL, type.modelKey)
                    .build(),
            ).withBlock(type.key)
        }
        for (type in SpikeType.entries) {
            if (VmuEnabled.isEnabled(type.key)) {
                RebarBlock.register(SpikesBlock::class.java, Material.BARRIER, type.key)
            }
        }
    }

    private fun registerResearch() {
        // 防御研究同时解锁 6 种锥刺与卓越火炬（卓越火炬由 MagnumTorch 模块注册）。
        VmuResearch.register(
            VmuKeys.DEFENSE,
            Material.IRON_BLOCK,
            cost = 25,
            unlocks = SpikeType.entries.map { it.key } + VmuKeys.MAGNUM_TORCH,
        )
    }

    private fun registerGuide() {
        for (type in SpikeType.entries) {
            VmuGuide.addItem(type.key)
        }
    }
}

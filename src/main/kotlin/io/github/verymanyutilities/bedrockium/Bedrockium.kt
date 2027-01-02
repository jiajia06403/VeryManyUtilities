package io.github.verymanyutilities.bedrockium

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import org.bukkit.Material

/**
 * 基岩 / 基岩锭（Bedrockium，复古 ExU）模块入口。
 *
 * 注册基岩、基岩锭、基岩块（物品 + 方块）、4 条合成配方、研究分类（bedrockium）与指南条目，
 * 并启动背包缓慢 IV / 噪音与毁灭之镐破坏基岩的监听器。
 * 依赖原版基岩与压缩圆石（三 / 四重）配方原料；被 `enabled.yml` 禁用或原料缺失时自动跳过。
 */
object Bedrockium {

    fun initialize() {
        val registered = buildList {
            if (VmuEnabled.isEnabled(VmuKeys.BEDROCK)) {
                RebarItem.register(
                    BedrockItem::class.java,
                    ItemStackBuilder.rebar(Material.BEDROCK, VmuKeys.BEDROCK).build(),
                )
                add(VmuKeys.BEDROCK)
            }
            if (VmuEnabled.isEnabled(VmuKeys.BEDROCKIUM_INGOT)) {
                RebarItem.register(
                    BedrockiumIngotItem::class.java,
                    ItemStackBuilder.rebar(Material.NETHERITE_INGOT, VmuKeys.BEDROCKIUM_INGOT).build(),
                )
                add(VmuKeys.BEDROCKIUM_INGOT)
            }
            if (VmuEnabled.isEnabled(VmuKeys.BEDROCKIUM_BLOCK)) {
                // 物品与方块材质必须一致（Rebar 放置校验），以原版下界合金块为物理载体。
                RebarItem.register(
                    BedrockiumBlockItem::class.java,
                    ItemStackBuilder.rebar(Material.NETHERITE_BLOCK, VmuKeys.BEDROCKIUM_BLOCK).build(),
                ).withBlock(VmuKeys.BEDROCKIUM_BLOCK)
                RebarBlock.register(BedrockiumBlock::class.java, Material.NETHERITE_BLOCK, VmuKeys.BEDROCKIUM_BLOCK)
                add(VmuKeys.BEDROCKIUM_BLOCK)
            }
        }
        if (registered.isEmpty()) return

        BedrockiumRecipes.register()
        VmuResearch.register(
            key = VmuKeys.BEDROCKIUM,
            icon = Material.BEDROCK,
            cost = 50,
            unlocks = registered,
        )
        registered.forEach { VmuGuide.addItem(it) }

        BedrockiumListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    fun shutdown() {
        BedrockiumListener.shutdown()
    }
}

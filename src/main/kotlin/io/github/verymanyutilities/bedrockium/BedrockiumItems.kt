package io.github.verymanyutilities.bedrockium

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer

/**
 * 基岩（Bedrock）：用毁灭之镐打碎原版基岩掉落的材料，最大堆叠 64。
 * 不可放置（Rebar 对无关联方块的物品会取消原版放置）。
 */
class BedrockItem(stack: ItemStack) : RebarItem(stack)

/** 基岩锭（Bedrockium Ingot）：基岩或压缩圆石合成的材料，最大堆叠 64。 */
class BedrockiumIngotItem(stack: ItemStack) : RebarItem(stack)

/** 基岩块（Block of Bedrockium）物品：9 个基岩锭合成的可放置储存方块。 */
class BedrockiumBlockItem(stack: ItemStack) : RebarItem(stack)

/**
 * 基岩块本体：以原版下界合金块为物理载体的普通储存方块（无特殊行为）。
 * 安装资源包后显示专属基岩块贴图，否则显示原版下界合金块。
 */
class BedrockiumBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

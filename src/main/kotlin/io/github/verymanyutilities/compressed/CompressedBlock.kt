package io.github.verymanyutilities.compressed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.block.Block
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer

/**
 * 压缩方块本体。
 *
 * 没有额外行为：放置、被破坏掉落自身（Rebar 默认使用同 key 的 [defaultItem]）、中键选取
 * 都走 [RebarBlock] 的默认实现。32 种压缩方块共用这一个类，具体是哪种方块由 Rebar 的
 * 方块 schema（key + 材质）决定。
 */
class CompressedBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

/**
 * 压缩方块对应的物品。
 *
 * 同样没有特殊行为（右键即按原版方式放置压缩方块）；物品与方块必须使用相同材质，
 * 这是 Rebar 放置校验（[io.github.pylonmc.rebar.item.RebarItemSchema.prePlace]）的要求。
 */
class CompressedBlockItem(stack: ItemStack) : RebarItem(stack)

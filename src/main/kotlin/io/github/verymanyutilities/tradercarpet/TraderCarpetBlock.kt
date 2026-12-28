package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 商人地毯本体（普通变体）。
 *
 * 物理载体为对应颜色的原版地毯；具体颜色由 Rebar 的方块 schema（key + 材质）决定。
 * 32 种地毯共用物品/方块行为，生成重定向逻辑在 [TraderCarpetManager]。
 */
open class TraderCarpetBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

/** 陷阱商人地毯：与 [TraderCarpetBlock] 的区别仅在于 Rebar 注册 key，用于 Manager 判断是否击杀商人。 */
class TrappedTraderCarpetBlock(
    block: Block,
    context: BlockCreateContext,
) : TraderCarpetBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

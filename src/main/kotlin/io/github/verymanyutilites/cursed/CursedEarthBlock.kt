package io.github.verymanyutilites.cursed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 诅咒之土（Cursed Earth，复古 ExU）。
 *
 * 方块本身没有状态，也不需要保存额外数据；实际刷怪逻辑由 [CursedEarthManager] 统一处理。
 */
class CursedEarthBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

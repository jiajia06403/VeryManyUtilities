package io.github.verymanyutilities.cursed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 诅咒之土（Cursed Earth，复古 ExU）。
 *
 * 方块本身没有状态，也不需要保存额外数据；刷怪、蔓延、光照退化逻辑由 [CursedEarthManager] 统一处理。
 * 活塞推动由 Rebar 的通用保护逻辑 [io.github.pylonmc.rebar.block.BlockListener] 拦截，
 * [CursedEarthManager] 中也额外做了显式兜底。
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

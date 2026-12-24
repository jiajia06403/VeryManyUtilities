package io.github.verymanyutilities.block

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 消音器：没有额外状态，作用半径内的声音由 [io.github.verymanyutilities.sound.SoundMufflerManager]
 * 在出站数据包层削减音量。
 */
class SoundMufflerBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

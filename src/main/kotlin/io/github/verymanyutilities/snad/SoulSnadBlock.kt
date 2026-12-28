package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 灵魂子沙（Soul Snad，移植自 Utilitarian）：以原版灵魂沙（[org.bukkit.Material.SOUL_SAND]）为载体。
 *
 * 保留灵魂沙的固有行为（减速站在其上方的实体、可种植下界疣），且不像普通子沙那样是下落方块；
 * 加速逻辑由 [SnadManager] 统一处理：仅加速其上方的下界疣，不套用普通子沙的高度上限分支。
 *
 * 与 [SnadBlock] 一样不实现 `FallingRebarBlockHandler`。
 */
class SoulSnadBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

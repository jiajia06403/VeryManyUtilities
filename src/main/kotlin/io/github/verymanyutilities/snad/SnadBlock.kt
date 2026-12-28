package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 子沙（Snad，移植自 Utilitarian / TheRoBrit 的 Snad）：普通子沙与红子沙共用此类。
 *
 * 方块以原版沙子 / 红沙（[org.bukkit.Material.SAND] / [org.bukkit.Material.RED_SAND]）为物理载体，
 * 因此甘蔗、仙人掌的种植规则天然沿用原版；加速生长与突破高度上限由 [SnadManager] 按原版随机刻
 * 抽样统一处理（Paper 没有自定义方块的随机刻钩子）。红子沙仅载体与配方不同，行为与普通子沙一致。
 *
 * 不实现 [io.github.pylonmc.rebar.block.interfaces.FallingRebarBlockHandler]：Rebar 会取消
 * 未实现该接口的沙类方块的下落（`EntityChangeBlockEvent`），因此子沙不会下落、可以悬空放置。
 */
class SnadBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )
}

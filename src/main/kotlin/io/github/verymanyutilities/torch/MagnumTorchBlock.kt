package io.github.verymanyutilities.torch

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 卓越火炬（Magnum Torch，复古 ExU）方块。
 *
 * 本体是不可见的 [org.bukkit.Material.BARRIER] 完整方块（只能放在方块上方）。
 * 放置后的外观完全由客户端资源包的火炬模型呈现（Rebar 方块贴图实体，1.4 格高的
 * 立式火炬模型，柄底与方块底面齐平）：
 * - 模型与物品图标一致，形变与贴图也一致；
 * - **未安装资源包时方块完全不可见**（BARRIER 没有默认外观），这是资源包化方案的取舍。
 *
 * 方块无任何需要暴露给资源包的状态，禁刷逻辑与区块索引由 [MagnumTorchManager] 统一处理。
 */
class MagnumTorchBlock : RebarBlock {

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context)

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)
}

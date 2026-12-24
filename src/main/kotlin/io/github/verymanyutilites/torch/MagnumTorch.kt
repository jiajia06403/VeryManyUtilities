package io.github.verymanyutilites.torch

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuGuide
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.VmuRecipes
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.key.Key
import org.bukkit.Material

/**
 * 卓越火炬（Magnum Torch，复古 ExU）模块入口。
 *
 * 注册物品、方块与禁刷管理器；研究与指南复用「防御」分类
 * （防御研究由 [io.github.verymanyutilites.spikes.Spikes] 注册，需在它之前调用本方法）。
 */
object MagnumTorch {

    fun initialize() {
        val plugin = VeryManyUtilitesAddon.instance

        // 物品与方块材质必须一致（Rebar 的放置校验）；用 item_model 把图标换成灵魂火把模型。
        RebarItem.register(
            MagnumTorchItem::class.java,
            ItemStackBuilder.rebar(Material.BARRIER, VmuKeys.MAGNUM_TORCH)
                .set(DataComponentTypes.ITEM_MODEL, Key.key("minecraft", "soul_torch"))
                .build(),
        ).withBlock(VmuKeys.MAGNUM_TORCH)
        RebarBlock.register(MagnumTorchBlock::class.java, Material.BARRIER, VmuKeys.MAGNUM_TORCH)

        // 配方产物来自物品注册表，必须在上面的物品注册之后才能注册。
        VmuRecipes.registerMagnumTorch()
        MagnumTorchManager.initialize(plugin)
        VmuGuide.addItem(VmuGuide.defensePage, VmuKeys.MAGNUM_TORCH)
    }
}

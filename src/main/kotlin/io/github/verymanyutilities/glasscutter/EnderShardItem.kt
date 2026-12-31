package io.github.verymanyutilities.glasscutter

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Material
import org.bukkit.inventory.ItemStack

/**
 * 末影碎片（Ender Shard，ExU2）。
 *
 * 纯材料，最大堆叠 8（对齐 ExU2 `setMaxStackSize(8)`）；由 末影珍珠 ×1 + 玻璃切割刀 ×1 无序合成 8 个。
 * 基材用海晶碎片（外形为碎片、颜色接近末影系列）。
 */
class EnderShardItem(stack: ItemStack) : RebarItem(stack) {

    companion object {
        /** 最大堆叠数（ExU2：8）。 */
        const val MAX_STACK_SIZE = 8

        /** 一次合成（一颗末影珍珠）产出的末影碎片数量。 */
        const val PER_CRAFT = 8

        /** 注册模板：海晶碎片基材，最大堆叠 8。 */
        fun newShard(): ItemStack =
            ItemStackBuilder.rebar(Material.PRISMARINE_SHARD, VmuKeys.ENDER_SHARD)
                .set(DataComponentTypes.MAX_STACK_SIZE, MAX_STACK_SIZE)
                .build()

        /** 是否为末影碎片（含任意数量堆叠）。 */
        fun isShard(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.ENDER_SHARD)
    }
}

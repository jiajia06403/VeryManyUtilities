package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.interfaces.FluidBufferRebarBlock
import io.github.pylonmc.rebar.block.interfaces.FluidTankRebarBlock
import io.github.pylonmc.rebar.block.interfaces.LogisticRebarBlock
import io.github.pylonmc.rebar.block.interfaces.VirtualInventoryRebarBlock
import io.github.pylonmc.rebar.fluid.RebarFluid
import io.github.pylonmc.rebar.logistics.slot.LogisticSlot
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.pylonmc.rebar.util.FLUID_EPSILON
import org.bukkit.inventory.ItemStack

/**
 * 把 Rebar 方块的库存数据追加到高级 BUD 的指纹字符串。
 *
 * 覆盖范围：
 * - [VirtualInventoryRebarBlock]：`getVirtualInventories()` 的全部虚拟库存（如机器内部槽位），
 *   物品按 [ItemStack.serializeItemsAsBytes] 序列化（含数量与全部组件），库存 / 名称按字典序排列保证指纹稳定；
 * - [LogisticRebarBlock]：全部物流组的 [LogisticSlot]（覆盖未实现虚拟库存接口的 Rebar 容器，
 *   以及只暴露物流槽位的机器），每个槽位记录物品（数量归一为 1 后序列化）与该槽位的 `getAmount()` 长整型数量。
 *
 * 原版容器（箱子 / 熔炉等）由 [appendBlockEntityState] 覆盖，这里只处理 Rebar 自定义库存。
 */
internal fun appendRebarContainerState(sb: StringBuilder, rebar: RebarBlock) {
    if (rebar is VirtualInventoryRebarBlock) {
        val inventories = rebar.getVirtualInventories()
        for (name in inventories.keys.sorted()) {
            val inventory = inventories[name] ?: continue
            sb.append("|vinv:").append(name).append('=')
            appendSerializedItems(sb, inventory.unsafeItems)
        }
    }
    if (rebar is LogisticRebarBlock) {
        val groups = rebar.getLogisticGroups()
        for (name in groups.keys.sorted()) {
            val group = groups[name] ?: continue
            sb.append("|lgrp:").append(name).append('=')
            for ((index, slot) in group.slots.withIndex()) {
                sb.append(index).append(':')
                appendLogisticSlot(sb, slot)
                sb.append(';')
            }
        }
    }
}

/**
 * 判断 Rebar 流体容器是否已满：
 * - [FluidTankRebarBlock]：容量大于 0 且当前液量达到容量（误差 [FLUID_EPSILON] 内）且液量大于 0；
 * - [FluidBufferRebarBlock]：任一已有缓冲的容量大于 0 且达到容量（其上界按已注册流体枚举）。
 *
 * 仅实现 [io.github.pylonmc.rebar.block.interfaces.FluidRebarBlock] 的其它方块（如机器 / 管道）
 * 不暴露容量，无法判断是否装满，返回 false。
 */
internal fun isRebarFluidContainerFull(rebar: RebarBlock?): Boolean {
    if (rebar is FluidTankRebarBlock) {
        val capacity = rebar.fluidCapacity
        val amount = rebar.fluidAmount
        return capacity > FLUID_EPSILON && amount > FLUID_EPSILON && amount >= capacity - FLUID_EPSILON
    }
    if (rebar is FluidBufferRebarBlock) {
        for (fluid in RebarRegistry.FLUIDS) {
            if (!rebar.hasFluid(fluid)) continue
            if (isBufferFull(rebar, fluid)) return true
        }
    }
    return false
}

private fun isBufferFull(buffer: FluidBufferRebarBlock, fluid: RebarFluid): Boolean {
    val capacity = buffer.fluidCapacity(fluid)
    val amount = buffer.fluidAmount(fluid)
    return capacity > FLUID_EPSILON && amount > FLUID_EPSILON && amount >= capacity - FLUID_EPSILON
}

private fun appendSerializedItems(sb: StringBuilder, items: Array<ItemStack?>) {
    try {
        appendEncoded(sb, encode(ItemStack.serializeItemsAsBytes(items)))
    } catch (e: Exception) {
        // 与 inventoryFingerprint 相同的兜底：极端自定义物品无法序列化时退化为类型 / 数量摘要。
        sb.append("fallback:").append(items.size)
        for (item in items) {
            if (item == null || item.isEmpty) {
                sb.append(",0")
            } else {
                sb.append(',').append(item.type.name).append('x').append(item.amount)
            }
        }
    }
}

private fun appendLogisticSlot(sb: StringBuilder, slot: LogisticSlot) {
    val stack = try {
        slot.getItemStack()
    } catch (e: Exception) {
        null
    }
    val amount = try {
        slot.getAmount()
    } catch (e: Exception) {
        0L
    }
    if (stack == null || stack.isEmpty || amount <= 0L) {
        sb.append('0')
        return
    }
    val single = stack.clone()
    single.amount = 1
    try {
        appendEncoded(sb, encode(ItemStack.serializeItemsAsBytes(arrayOf<ItemStack?>(single))))
        sb.append('x').append(amount)
    } catch (e: Exception) {
        sb.append(stack.type.name).append('x').append(amount)
    }
}

/** 长度前缀编码，避免序列化字节中的分隔符造成指纹歧义。 */
private fun appendEncoded(sb: StringBuilder, value: String) {
    sb.append(value.length).append('#').append(value)
}

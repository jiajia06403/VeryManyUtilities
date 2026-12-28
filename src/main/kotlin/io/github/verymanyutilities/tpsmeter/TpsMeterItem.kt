package io.github.verymanyutilities.tpsmeter

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** TPS 计量器物品（名称与 lore 使用语言文件中的 `item.tps_meter.name/lore`）。 */
class TpsMeterItem(stack: ItemStack) : RebarItem(stack)

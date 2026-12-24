package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** 城堡门物品（名称与 lore 使用语言文件中的 `item.<key>.name/lore`）。 */
class CastleDoorItem(stack: ItemStack) : RebarItem(stack)

package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** 方块更新检测器物品（普通 BUD）：仅负责放置，状态全部保存在方块自身。 */
class BudItem(stack: ItemStack) : RebarItem(stack)

/** 方块更新检测器(高级)物品：仅负责放置，状态全部保存在方块自身。 */
class AdvancedBudItem(stack: ItemStack) : RebarItem(stack)

/** 红石钟物品：仅负责放置，状态全部保存在方块自身。 */
class RedstoneClockItem(stack: ItemStack) : RebarItem(stack)

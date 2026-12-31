package io.github.verymanyutilities.scanner

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** 扫描仪物品：仅负责放置，目标与朝向全部保存在方块自身。 */
class ScannerItem(stack: ItemStack) : RebarItem(stack)

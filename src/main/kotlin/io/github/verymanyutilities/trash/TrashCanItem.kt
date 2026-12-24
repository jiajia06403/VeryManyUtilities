package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/**
 * 垃圾桶物品：常规可放置方块物品，名称与 lore 由 Rebar 从语言文件
 * `item.trash_can.name` / `item.trash_can.lore` 读取。
 */
class TrashCanItem(stack: ItemStack) : RebarItem(stack)

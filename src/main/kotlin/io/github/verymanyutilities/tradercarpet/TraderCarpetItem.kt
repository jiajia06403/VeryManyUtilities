package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.item.RebarItem
import org.bukkit.inventory.ItemStack

/** 商人地毯物品：右键按原版地毯方式放置，具体行为由 Rebar 方块 schema 与 [TraderCarpetManager] 决定。 */
class TraderCarpetItem(stack: ItemStack) : RebarItem(stack)

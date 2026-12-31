package io.github.verymanyutilities.dropofevil

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.formatNumber
import org.bukkit.inventory.ItemStack

/**
 * 邪恶点滴（Drop of Evil）物品。
 *
 * 材料，最大堆叠 64，不可合成；凋灵骷髅的稀有掉落物（见 [DropOfEvilListener]）。
 * 右键泥土 / 草方块会将其腐化为诅咒之土（见 [DropOfEvilListener.onInteract]）。
 * 名称与 lore 使用语言文件中的 `item.drop_of_evil.name/lore`。
 */
class DropOfEvilItem(stack: ItemStack) : RebarItem(stack) {

    /** 供 `item.drop_of_evil.lore` 中的 `%drop_chance%` 使用（基础掉率，百分比）。 */
    override fun getPlaceholders(): List<RebarArgument> {
        val chance = DropOfEvilConfig.settings.dropChance
        return listOf(
            RebarArgument.of("drop_chance", formatNumber(chance * 100.0) + "%"),
        )
    }

    companion object {
        /** 判断物品栈是否为邪恶点滴（与 `RebarItem.isRebarItem` 一致，按物品 key 判定）。 */
        fun isDropOfEvil(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.DROP_OF_EVIL)
    }
}

package io.github.verymanyutilities.trowel

import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.interfaces.BlockBreakRebarItemHandler
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemEnchantments
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 瓦刀（Trowel，ExU2 复古）。
 *
 * 以铁铲为底材（可附魔、可用铁锭在铁砧修复），耐久 250、最大堆叠 1：
 * - 对 `#minecraft:mineable/shovel` 方块挖掘速度 4.0、每破坏一格消耗 1 耐久，其余方块等同徒手；
 * - 破坏 `#minecraft:mineable/shovel` 方块时临时附加 1 级精准采集（与原版 ExU2 的
 *   `ItemTrowel#onBlockStartBreak` 一致：只对有效方块生效、不常驻），原版掉落 / 耐久 / 附魔
 *   逻辑全部照常运行，下一游戏刻移除这枚临时附魔；
 * - 玩家自行附上的精准采集 / 时运等按原版规则生效，不会被剥离。
 */
class TrowelItem(stack: ItemStack) : RebarItem(stack), BlockBreakRebarItemHandler {

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onBreakBlock(event: BlockBreakEvent, priority: EventPriority) {
        if (event.isCancelled || !event.isDropItems) return
        val player = event.player
        if (player.gameMode == GameMode.CREATIVE) return
        // 只有铲子有效方块才临时附加精准采集；其余方块保持原版（无精准）结果。
        if (!Tag.MINEABLE_SHOVEL.isTagged(event.block.type)) return

        val tool = player.inventory.itemInMainHand
        if (!RebarItem.isRebarItem(tool, VmuKeys.TROWEL)) return
        // 已经有精准采集（玩家自己附的）：交给原版逻辑处理，不重复注入。
        if (hasSilkTouch(tool)) return

        val existing = tool.getData(DataComponentTypes.ENCHANTMENTS)?.enchantments().orEmpty()
        tool.setData(
            DataComponentTypes.ENCHANTMENTS,
            ItemEnchantments.itemEnchantments()
                .addAll(existing)
                .add(Enchantment.SILK_TOUCH, 1)
                .build(),
        )
        // 通过物品栏写回，确保原版在事件之后读取主手物品计算掉落时看到精准采集。
        player.inventory.setItemInMainHand(tool)
        scheduleSilkRemoval(player)
    }

    /** 等原版用带精准采集的工具算完掉落与耐久后，在下一游戏刻把临时附魔摘掉。 */
    private fun scheduleSilkRemoval(player: Player) {
        val id = player.uniqueId
        if (!pendingRemovals.add(id)) return
        val plugin = VeryManyUtilitiesAddon.instance
        plugin.server.scheduler.runTask(plugin, Runnable {
            pendingRemovals.remove(id)
            val online = plugin.server.getPlayer(id) ?: return@Runnable
            val tool = online.inventory.itemInMainHand
            if (!RebarItem.isRebarItem(tool, VmuKeys.TROWEL)) return@Runnable
            if (removeSilkTouch(tool)) online.inventory.setItemInMainHand(tool)
        })
    }

    companion object {
        const val MAX_DURABILITY = 250
        const val MINING_SPEED = 4.0f
        const val MINING_DURABILITY_DAMAGE = 1

        /** 已排期移除临时精准采集的玩家，避免同一刻连续破坏时重复排期。 */
        private val pendingRemovals: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

        /** 物品注册模板：铁铲材质 + 250 耐久 + 最大堆叠 1 + 铲子挖掘规则（速度 4，耗耐久 1）+ 关闭附魔光效。 */
        fun newTrowel(): ItemStack =
            ItemStackBuilder.rebar(Material.IRON_SHOVEL, VmuKeys.TROWEL)
                .durability(MAX_DURABILITY)
                .shovel(MINING_SPEED, MINING_DURABILITY_DAMAGE)
                .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false)
                .build()

        private fun hasSilkTouch(stack: ItemStack): Boolean =
            stack.getData(DataComponentTypes.ENCHANTMENTS)
                ?.enchantments()
                ?.containsKey(Enchantment.SILK_TOUCH) == true

        /** 只摘掉精准采集，保留其他附魔；摘空后移除整个附魔组件。返回是否发生了修改。 */
        private fun removeSilkTouch(stack: ItemStack): Boolean {
            val data = stack.getData(DataComponentTypes.ENCHANTMENTS) ?: return false
            if (!data.enchantments().containsKey(Enchantment.SILK_TOUCH)) return false
            val remaining = data.enchantments().filterKeys { it != Enchantment.SILK_TOUCH }
            if (remaining.isEmpty()) {
                stack.unsetData(DataComponentTypes.ENCHANTMENTS)
            } else {
                stack.setData(DataComponentTypes.ENCHANTMENTS, ItemEnchantments.itemEnchantments(remaining))
            }
            return true
        }
    }
}

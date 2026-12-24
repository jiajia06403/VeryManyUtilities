package io.github.verymanyutilities.castle

import io.github.verymanyutilities.VmuKeys
import org.bukkit.Keyed
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin

/**
 * 城堡门填方块 / 拆方块的动态结果与旧方块返还（参照 RebarIllumination `LampRecipeListener` 换芯）。
 *
 * 原版合成结果固定，而填入 / 拆出需要按矩阵中实际城堡门的当前填充重算产物，并返还旧方块：
 * - 填入：框架（或已填充门）+ 完整方块 → 新填充的城堡门；若原本已有填充，返还旧方块（等价于换芯）；
 * - 拆出：已填充门单独放入 → 空框架，旧方块在合成后返还；空框架单独放入时结果置空，避免白白消耗。
 *
 * 结果在 [onPrepareCraft] 的 `HIGHEST` 覆盖（Rebar 在 `LOWEST` 完成研究校验与宽匹配）；
 * 旧方块在 [onCraft] 按输入门计算并放进玩家背包（放不下则掉落），等价于原版水桶返还空桶。
 */
object CastleDoorRecipeListener : Listener {

    /** Rebar 为每条配方自动注册的 dummy 配方前缀。 */
    private const val DUMMY_PREFIX = "internal_dummy_"

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val rawKey = normalizeKey(event.recipe as? Keyed) ?: return
        if (rawKey.namespace != VmuKeys.CASTLE_DOOR_FRAME.namespace) return

        val inventory = event.inventory
        if (inventory.result == null) return

        val filledSlots = inventory.matrix.mapIndexedNotNull { index, stack ->
            stack?.takeUnless { it.isEmpty }?.let { index to it }
        }

        when (rawKey.key) {
            CastleDoorRecipes.FILL_RECIPE -> {
                val doorSlot = filledSlots.firstOrNull { CastleDoorVariants.isDoorStack(it.second) } ?: return
                val blockSlot = filledSlots.firstOrNull { it.first != doorSlot.first } ?: return
                val target = blockSlot.second.type.takeIf { it in CastleDoorVariants.FULL_CUBE_MATERIALS } ?: return
                val current = CastleDoorVariants.fillOf(doorSlot.second)
                // 同方块等于无变化，置空结果避免白白消耗原料。
                inventory.result = if (target == current) null else CastleDoorVariants.stack(target)
            }

            CastleDoorRecipes.UNFILL_RECIPE -> {
                val door = filledSlots.firstOrNull { CastleDoorVariants.isDoorStack(it.second) }?.second ?: return
                val current = CastleDoorVariants.fillOf(door)
                inventory.result = if (current == null) null else CastleDoorVariants.frameStack()
            }
        }
    }

    /**
     * 填入 / 拆出不允许 shift 批量合成：一次点击可能对应多次产出，
     * 而旧方块返还必须按次数逐份给，无法在单次事件里准确算份数。
     * 放在 `HIGHEST`（早于 [onCraft] 的 `MONITOR`），取消后 [onCraft] 不再返还。
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftPre(event: CraftItemEvent) {
        val rawKey = normalizeKey(event.recipe as? Keyed) ?: return
        if (rawKey.namespace != VmuKeys.CASTLE_DOOR_FRAME.namespace) return
        if (rawKey.key != CastleDoorRecipes.FILL_RECIPE && rawKey.key != CastleDoorRecipes.UNFILL_RECIPE) return
        if (event.isShiftClick) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val rawKey = normalizeKey(event.recipe as? Keyed) ?: return
        if (rawKey.namespace != VmuKeys.CASTLE_DOOR_FRAME.namespace) return
        if (rawKey.key != CastleDoorRecipes.FILL_RECIPE && rawKey.key != CastleDoorRecipes.UNFILL_RECIPE) return

        val player = event.whoClicked as? Player ?: return
        val door = event.inventory.matrix.firstOrNull { CastleDoorVariants.isDoorStack(it) } ?: return
        val oldFill = CastleDoorVariants.fillOf(door) ?: return

        val leftovers = player.inventory.addItem(ItemStack(oldFill))
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    /**
     * 去掉 Rebar 的 dummy 配方前缀与统一的 `crafting/` 目录前缀，拿到我们注册的配方名。
     *
     * Rebar 的 dummy key 形如 `internal_dummy_crafting/castle_door_fill`（直接拼接原始 key），
     * 而本 addon 的配方 key 统一带 `crafting/` 前缀，需两层都剥掉才能与常量比较。
     */
    private fun normalizeKey(keyed: Keyed?): NamespacedKey? {
        val key = keyed?.key ?: return null
        val raw = key.key.removePrefix(DUMMY_PREFIX).removePrefix("crafting/")
        return NamespacedKey(key.namespace, raw)
    }
}

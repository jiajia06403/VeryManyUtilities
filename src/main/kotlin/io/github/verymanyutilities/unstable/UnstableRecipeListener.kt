package io.github.verymanyutilities.unstable

import io.github.verymanyutilities.VmuKeys
import io.github.pylonmc.rebar.item.research.Research.Companion.canCraft
import org.bukkit.Keyed
import org.bukkit.Material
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
 * 分割徽章相关配方的动态结果与徽章返还（参照 [io.github.verymanyutilities.castle.CastleDoorRecipeListener]）。
 *
 * - 不稳定金属 / 粒 / 莫比乌斯锭：按徽章状态与行类型（铁锭 / 金粒）重算结果，禁止未激活徽章；
 * - 合成后返还徽章（不消耗物品，仅扣 1 次使用次数；伪逆徽章无限耐久不扣）；
 * - 结果在 `HIGHEST` 覆盖（Rebar 在 `LOWEST` 完成研究与宽匹配），返还放在 `MONITOR`。
 *
 * 配方形状是 3 行 1 列，可放在 3×3 合成表的任意一列，因此按列扫描矩阵而不是写死槽位。
 */
object UnstableRecipeListener : Listener {

    private const val DUMMY_PREFIX = "internal_dummy_"

    private enum class Action { NONE, METAL, NUGGET }

    private data class Column(val top: ItemStack?, val middle: ItemStack?)

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val matrix = event.inventory.matrix
        val action = resolveAction(event.recipe as? Keyed)
        if (action == Action.NONE) return

        val column = sigilColumn(matrix) ?: return
        val sigil = column.middle
        val state = DivisionSigilItem.stateOf(sigil)
        val top = column.top?.type

        val outcome: Pair<ItemStack?, NamespacedKey?> = when (action) {
            Action.METAL, Action.NUGGET -> when {
                state == DivisionSigilItem.STATE_INACTIVE -> null to null
                action == Action.NUGGET -> UnstableMetals.nugget() to VmuKeys.UNSTABLE_NUGGET
                state == DivisionSigilItem.STATE_PSEUDO && top == Material.IRON_INGOT ->
                    UnstableMetals.mobiusIngot() to VmuKeys.MOBIUS_INGOT
                top == Material.IRON_INGOT -> UnstableMetals.freshIngot() to VmuKeys.UNSTABLE_INGOT
                else -> null to null
            }

            Action.NONE -> null to null
        }
        // 手动覆盖结果后 Rebar 的低优先级研究校验不会再拦住，这里自行校验观众的研究解锁。
        val rawResult = outcome.first
        val requiredResearch = outcome.second
        val viewer = event.viewers.filterIsInstance<Player>().firstOrNull()
        val result = rawResult?.takeIf {
            requiredResearch == null || viewer == null || viewer.canCraft(requiredResearch, false)
        }
        event.inventory.result = result
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftPre(event: CraftItemEvent) {
        if (resolveAction(event.recipe as? Keyed) == Action.NONE) return
        // 这些配方涉及徽章次数消耗与返还，禁止 shift 批量合成。
        if (event.isShiftClick) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val matrix = event.inventory.matrix
        if (resolveAction(event.recipe as? Keyed) == Action.NONE) return
        val sigil = sigilColumn(matrix)?.middle ?: return

        val player = event.whoClicked as? Player ?: return
        val consumed = DivisionSigilItem.consumeUse(sigil)
        val leftovers = player.inventory.addItem(consumed)
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    /**
     * 判定当前矩阵要做哪种操作。
     *
     * 只处理我们注册的金属 / 粒配方 key（避免任意排列被误判）。
     */
    private fun resolveAction(recipe: Keyed?): Action {
        val key = normalizeKey(recipe) ?: return Action.NONE
        if (key.namespace != VmuKeys.DIVISION_SIGIL.namespace) return Action.NONE
        return when (key.key) {
            UnstableRecipes.METAL_RECIPE -> Action.METAL
            UnstableRecipes.NUGGET_RECIPE -> Action.NUGGET
            else -> Action.NONE
        }
    }

    /** 返回中间格是分割徽章的那一列（3 行 1 列，可位于任意列偏移）。 */
    private fun sigilColumn(matrix: Array<ItemStack?>): Column? {
        for (c in 0..2) {
            val middle = matrix.getOrNull(c + 3)
            if (DivisionSigilItem.isSigil(middle)) {
                return Column(matrix.getOrNull(c), middle)
            }
        }
        return null
    }

    private fun normalizeKey(keyed: Keyed?): NamespacedKey? {
        val key = keyed?.key ?: return null
        val raw = key.key.removePrefix(DUMMY_PREFIX)
        return if (raw == key.key) key else NamespacedKey(key.namespace, raw)
    }
}

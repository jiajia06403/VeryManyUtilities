package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.research.Research.Companion.canCraft
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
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
 *   激活徽章切出的不稳定金属锭为 [UnstableMetals.freshIngot]（会爆炸的易爆锭，最大堆叠 1），
 *   稳定普通锭只来自指南 / 9 粒合成，不经过本监听器；
 * - 合成后返还徽章（不消耗物品，仅扣 1 次使用次数；伪逆徽章无限耐久不扣）；
 * - 结果在 `HIGHEST` 覆盖（Rebar 在 `LOWEST` 完成研究与宽匹配），返还放在 `MONITOR`。
 *
 * 配方形状是 3 行 1 列，可放在 3×3 合成表的任意一列，因此按列扫描矩阵而不是写死槽位。
 *
 * 识别方式：直接按合成格内容判定（徽章在中间 + 上方铁锭 / 金粒 + 下方钻石，其余格为空），
 * 不依赖 `event.recipe`。
 * 1. 原版 / Rebar 的配方匹配可能因物品带组件（改名、LORE、序列化往返）而失败，此时
 *    `event.recipe` 为 null，Rebar 的兜底匹配也不会执行，只能由本监听器按矩阵重算结果；
 * 2. 旧实现拿 `event.recipe.key` 的完整路径（`crafting/sigil_metal`）去比裸名
 *    （`sigil_metal`），永远不相等，导致本监听器整段失效（徽章不返还、次数不扣、未激活徽章照常可合成）。
 */
object UnstableRecipeListener : Listener {

    private enum class Action { NONE, METAL, NUGGET }

    /** 命中的配方：动作、徽章格与顶部材料格。 */
    private data class Match(val action: Action, val sigil: ItemStack, val top: ItemStack)

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val matrix = event.inventory.matrix
        // 只处理本模块的配方形状；其他配方（包括原版配方）不触碰。
        val match = match(matrix) ?: return
        val state = DivisionSigilItem.stateOf(match.sigil)

        val outcome: Pair<ItemStack?, NamespacedKey?> = when (match.action) {
            Action.METAL, Action.NUGGET -> when {
                state == DivisionSigilItem.STATE_INACTIVE -> null to null
                match.action == Action.NUGGET -> UnstableMetals.nugget() to VmuKeys.UNSTABLE_NUGGET
                // 激活徽章 + 铁锭 → 会爆炸的不稳定金属锭（fresh / 10 秒倒计时）；伪逆徽章 → 莫比乌斯锭。
                state == DivisionSigilItem.STATE_PSEUDO && match.top.type == Material.IRON_INGOT ->
                    UnstableMetals.mobiusIngot() to VmuKeys.MOBIUS_INGOT
                else -> UnstableMetals.freshIngot() to VmuKeys.UNSTABLE_INGOT
            }

            Action.NONE -> null to null
        }
        // 手动覆盖结果后 Rebar 的低优先级研究校验不会再拦住，这里自行校验产物注册状态与研究解锁。
        val rawResult = outcome.first
        val requiredResearch = outcome.second
        val viewer = event.viewers.filterIsInstance<Player>().firstOrNull()
        val result = rawResult?.takeIf {
            requiredResearch == null ||
                (RebarRegistry.ITEMS[requiredResearch] != null &&
                    (viewer == null || viewer.canCraft(requiredResearch, false)))
        }
        event.inventory.result = result
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftPre(event: CraftItemEvent) {
        if (match(event.inventory.matrix) == null) return
        // 这些配方涉及徽章次数消耗与返还，禁止 shift 批量合成。
        if (event.isShiftClick) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val match = match(event.inventory.matrix) ?: return
        val player = event.whoClicked as? Player ?: return
        val consumed = DivisionSigilItem.consumeUse(match.sigil)
        val leftovers = player.inventory.addItem(consumed)
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    /**
     * 按 3×3 合成格内容识别不稳定金属系列配方（3 行 1 列，可位于任意列，其余格必须为空）。
     *
     * 材料判定与原配方一致：徽章任意状态均可，顶部材料 / 钻石必须是原版材质（排除同材质 Rebar 物品，
     * 例如以不稳定金属锭冒充铁锭）；材料上的改名、LORE 等组件不影响识别。
     */
    private fun match(matrix: Array<ItemStack?>): Match? {
        if (matrix.size != 9) return null
        for (c in 0..2) {
            val top = matrix[c]?.takeUnless { it.isEmpty } ?: continue
            val middle = matrix[c + 3]?.takeUnless { it.isEmpty } ?: continue
            val bottom = matrix[c + 6]?.takeUnless { it.isEmpty } ?: continue
            if (!DivisionSigilItem.isSigil(middle)) continue
            if (!isVanilla(bottom, Material.DIAMOND)) continue

            val action = when {
                isVanilla(top, Material.IRON_INGOT) -> Action.METAL
                isVanilla(top, Material.GOLD_NUGGET) -> Action.NUGGET
                else -> continue
            }
            if (!othersEmpty(matrix, c)) continue
            return Match(action, middle, top)
        }
        return null
    }

    private fun othersEmpty(matrix: Array<ItemStack?>, column: Int): Boolean {
        for (i in 0..8) {
            if (i == column || i == column + 3 || i == column + 6) continue
            val stack = matrix[i]
            if (stack != null && !stack.isEmpty) return false
        }
        return true
    }

    private fun isVanilla(stack: ItemStack, material: Material): Boolean =
        stack.type == material && !RebarItem.isRebarItem(stack)
}

package io.github.verymanyutilities.castle

import io.github.verymanyutilities.VmuKeys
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
import org.bukkit.inventory.CraftingInventory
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
 *
 * Shift 批量合成由 [onCraftPre] 取消原版流程后自行模拟多次单次合成：每合成一次逐个消耗门 / 方块、
 * 产出结果并把旧方块返还给玩家；背包放不下下一份结果时停止（旧方块放不下则照常掉落）。
 */
object CastleDoorRecipeListener : Listener {

    /** Rebar 0.47 及更早版本为每条配方注册的 dummy 配方前缀（0.48 起已移除，保留仅为向前兼容）。 */
    private const val DUMMY_PREFIX = "internal_dummy_"

    /** 3×3 合成格在 [CraftingInventory] 中的槽位：0 为结果槽，1..9 为矩阵。 */
    private val MATRIX_SLOTS = 1..9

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
                val blockSlot = filledSlots.firstOrNull {
                    it.first != doorSlot.first && CastleDoorVariants.isFullCubeBlockStack(it.second)
                } ?: return
                val target = blockSlot.second.type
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
     * 填入 / 拆出的 shift 批量合成：原版一次点击会按矩阵连续合成多次，而旧方块返还必须逐份给，
     * 无法在单次事件里按原版逻辑准确计算，因此取消原版流程后由 [batchCraft] 自行循环模拟单次合成。
     * 放在 `HIGHEST`（早于 [onCraft] 的 `MONITOR`），取消后 [onCraft] 不再重复返还。
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftPre(event: CraftItemEvent) {
        val rawKey = normalizeKey(event.recipe as? Keyed) ?: return
        if (rawKey.namespace != VmuKeys.CASTLE_DOOR_FRAME.namespace) return
        val recipe = rawKey.key
        if (recipe != CastleDoorRecipes.FILL_RECIPE && recipe != CastleDoorRecipes.UNFILL_RECIPE) return
        if (!event.isShiftClick) return

        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        batchCraft(player, event.inventory, recipe)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val rawKey = normalizeKey(event.recipe as? Keyed) ?: return
        if (rawKey.namespace != VmuKeys.CASTLE_DOOR_FRAME.namespace) return
        if (rawKey.key != CastleDoorRecipes.FILL_RECIPE && rawKey.key != CastleDoorRecipes.UNFILL_RECIPE) return

        val player = event.whoClicked as? Player ?: return
        val door = event.inventory.matrix.firstOrNull { CastleDoorVariants.isDoorStack(it) } ?: return
        val oldFill = CastleDoorVariants.fillOf(door) ?: return

        giveOrDrop(player, ItemStack(oldFill))
    }

    // ---- Shift 批量合成 ----

    private fun batchCraft(player: Player, inventory: CraftingInventory, recipe: String) {
        when (recipe) {
            CastleDoorRecipes.FILL_RECIPE -> batchFill(player, inventory)
            CastleDoorRecipes.UNFILL_RECIPE -> batchUnfill(player, inventory)
        }
    }

    /** 逐次拆出：每次消耗 1 个已填充城堡门，产出 1 个空框架并返还其内部方块。 */
    private fun batchUnfill(player: Player, inventory: CraftingInventory) {
        while (true) {
            val doorSlot = MATRIX_SLOTS.firstOrNull { slot ->
                val stack = inventory.getItem(slot)
                CastleDoorVariants.isDoorStack(stack) && CastleDoorVariants.fillOf(stack) != null
            } ?: return
            val frame = CastleDoorVariants.frameStack() ?: return
            if (!canFit(player, frame)) return
            val oldFill = CastleDoorVariants.fillOf(inventory.getItem(doorSlot)) ?: return

            consumeOne(inventory, doorSlot)
            giveOrDrop(player, frame)
            giveOrDrop(player, ItemStack(oldFill))
        }
    }

    /**
     * 逐次填入 / 换芯：每次选一对「城堡门 + 不同填充的完整方块」，消耗各 1 个，
     * 产出新填充的城堡门，并在原本已有填充时返还旧方块。没有合法组合时停止。
     */
    private fun batchFill(player: Player, inventory: CraftingInventory) {
        while (true) {
            var doorSlot = -1
            var blockSlot = -1
            var target: Material? = null

            for (candidateDoor in MATRIX_SLOTS) {
                val door = inventory.getItem(candidateDoor)
                if (!CastleDoorVariants.isDoorStack(door)) continue
                val current = CastleDoorVariants.fillOf(door)
                for (candidateBlock in MATRIX_SLOTS) {
                    if (candidateBlock == candidateDoor) continue
                    val block = inventory.getItem(candidateBlock)
                    if (!CastleDoorVariants.isFullCubeBlockStack(block)) continue
                    val material = block!!.type
                    if (material == current) continue
                    doorSlot = candidateDoor
                    blockSlot = candidateBlock
                    target = material
                    break
                }
                if (target != null) break
            }

            val targetMaterial = target ?: return
            val result = CastleDoorVariants.stack(targetMaterial) ?: return
            if (!canFit(player, result)) return
            val oldFill = CastleDoorVariants.fillOf(inventory.getItem(doorSlot))

            consumeOne(inventory, doorSlot)
            consumeOne(inventory, blockSlot)
            giveOrDrop(player, result)
            if (oldFill != null) {
                giveOrDrop(player, ItemStack(oldFill))
            }
        }
    }

    private fun consumeOne(inventory: CraftingInventory, slot: Int) {
        val stack = inventory.getItem(slot) ?: return
        if (stack.amount <= 1) {
            inventory.setItem(slot, null)
        } else {
            val remaining = stack.clone()
            remaining.amount = stack.amount - 1
            inventory.setItem(slot, remaining)
        }
    }

    private fun giveOrDrop(player: Player, stack: ItemStack) {
        val leftovers = player.inventory.addItem(stack)
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    /** 判断玩家背包能否完整容纳 [stack]（不实际放入）。 */
    private fun canFit(player: Player, stack: ItemStack): Boolean {
        var remaining = stack.amount
        val max = stack.maxStackSize
        for (item in player.inventory.storageContents) {
            if (item == null || item.isEmpty) {
                remaining -= max
            } else if (item.isSimilar(stack)) {
                remaining -= (max - item.amount).coerceAtLeast(0)
            }
            if (remaining <= 0) return true
        }
        return false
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

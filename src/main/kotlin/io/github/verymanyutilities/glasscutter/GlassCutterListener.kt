package io.github.verymanyutilities.glasscutter

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin

/**
 * 玻璃切割刀的两项功能监听。
 *
 * ## 1. 完整采集玻璃（破坏掉落）
 *
 * ExU2 在破坏玻璃前临时给切割刀附加精准采集、离开玻璃时移除，使玻璃类方块掉落自身。
 * 这里用等价且更安全的方式实现：在 [BlockBreakEvent] 的 `MONITOR`（事件已确认不被取消）阶段，
 * 手持玻璃切割刀破坏玻璃类方块（[GlassCutterItem.isGlass]）时关闭原版掉落并手动掉落方块自身。
 * 创造模式不处理（与 ExU2 一致：创造模式不附加精准采集）；其余方块完全不受影响。
 * 耐久由原版工具逻辑消耗（切割刀的 TOOL 规则对玻璃类方块 `correct_for_drops = true`、每次 1 点）。
 *
 * ## 2. 末影珍珠 + 玻璃切割刀 → 末影碎片 ×8（催化剂，耗 1 耐久）
 *
 * 配方本身是普通的 Rebar 无序配方（见 [GlassCutter]），这里只负责催化剂的返还与耐久：
 * - 普通拿取（左键 / 右键 / 数字键 / 丢弃键等一次合成）：原版正常消耗合成格里的珍珠与切割刀，
 *   在 `CraftItemEvent` 的 `MONITOR`（此时合成格尚未被原版扣除，[CraftItemEvent.getInventory] 的矩阵仍可读）
 *   按合成格里的切割刀生成「耐久 +1」的副本发回玩家；耐久耗尽则损坏（播破损音效，不返还）。
 *   创造模式不耗耐久（合成格本来就不被消耗），直接跳过。
 * - Shift 批量合成：原版一次点击会连续合成多次且可能弄丢催化剂的耐久语义，因此由 [onCraftPre]
 *   在 `HIGHEST` 取消原版流程，再按单次合成逻辑循环模拟：每次消耗 1 颗末影珍珠、切割刀耗 1 耐久
 *   （耗尽即损坏）、产出 8 末影碎片；背包放不下下一份产物时停止。2×2 玩家合成格只模拟一次。
 *
 * 所有返还都使用 `addItem`，放不下则掉落在玩家脚下（与原版容器物品返还一致），不吞物品也不复制。
 */
object GlassCutterListener : Listener {

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    // ---- 破坏玻璃类方块：掉落方块自身 ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val material = event.block.type
        if (!GlassCutterItem.isGlass(material)) return

        val player = event.player
        if (player.gameMode == GameMode.CREATIVE) return
        if (!GlassCutterItem.isCutter(player.inventory.itemInMainHand)) return
        // 其它插件已经关闭掉落时不擅自补掉落，避免与保护 / 自动采集插件冲突。
        if (!event.isDropItems) return

        event.isDropItems = false
        event.block.world.dropItemNaturally(
            event.block.location.add(0.5, 0.5, 0.5),
            ItemStack(material),
        )
    }

    // ---- 合成：Shift 批量合成（取消原版并自行模拟） ----

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraftPre(event: CraftItemEvent) {
        if (!event.isShiftClick) return
        val inventory = event.inventory
        val result = inventory.result ?: return
        if (result.isEmpty || !EnderShardItem.isShard(result)) return
        if (match(inventory.matrix) == null) return

        val player = event.whoClicked as? Player ?: return
        // 创造模式合成不消耗材料，原版流程即可（也不会消耗切割刀）。
        if (player.gameMode == GameMode.CREATIVE) return

        event.isCancelled = true
        val maxCrafts = if (inventory.matrix.size == 9) Int.MAX_VALUE else 1
        batchCraft(player, inventory, maxCrafts)
    }

    // ---- 合成：普通拿取，返还扣过耐久的切割刀 ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        // Shift 批量合成已在上面的 HIGHEST 处理（取消后本方法因 ignoreCancelled 不会执行）。
        if (event.isShiftClick) return
        val inventory = event.inventory
        val result = inventory.result ?: return
        if (result.isEmpty || !EnderShardItem.isShard(result)) return
        val slots = match(inventory.matrix) ?: return

        val player = event.whoClicked as? Player ?: return
        if (player.gameMode == GameMode.CREATIVE) return

        // 此刻原版还没扣除合成格：这里的切割刀就是即将被消耗的那一把。
        val cutter = inventory.getItem(slots.cutter) ?: return
        val next = GlassCutterItem.useOnce(cutter)
        if (next != null) giveOrDrop(player, next) else playBreakSound(player)
    }

    /** Shift 批量合成：循环模拟单次合成（每次 1 珍珠 + 1 切割刀耐久 → 8 末影碎片）。 */
    private fun batchCraft(player: Player, inventory: CraftingInventory, maxCrafts: Int) {
        val shards = RebarRegistry.ITEMS[VmuKeys.ENDER_SHARD]?.createNewItemStack() ?: return
        shards.amount = EnderShardItem.PER_CRAFT
        var crafts = 0
        while (crafts < maxCrafts) {
            val slots = match(inventory.matrix) ?: return
            val pearl = inventory.getItem(slots.pearl) ?: return
            val cutter = inventory.getItem(slots.cutter) ?: return
            // 背包放不下下一份产物就停手（不消耗珍珠 / 耐久）。
            if (!canFit(player, shards)) return

            // 消耗 1 颗末影珍珠。
            if (pearl.amount <= 1) {
                inventory.setItem(slots.pearl, null)
            } else {
                val remaining = pearl.clone()
                remaining.amount = pearl.amount - 1
                inventory.setItem(slots.pearl, remaining)
            }

            // 切割刀不消耗，只扣 1 点耐久；耐久耗尽时损坏。
            val next = GlassCutterItem.useOnce(cutter)
            if (next != null) {
                inventory.setItem(slots.cutter, next)
            } else {
                inventory.setItem(slots.cutter, null)
                playBreakSound(player)
            }

            giveOrDrop(player, shards.clone())
            crafts++
        }
    }

    /** 合成格中恰好只有「1 颗原版末影珍珠 + 1 把玻璃切割刀」时返回两者槽位，否则返回 null。 */
    private fun match(matrix: Array<ItemStack?>): Slots? {
        if (matrix.size != 4 && matrix.size != 9) return null
        var pearl = -1
        var cutter = -1
        var filled = 0
        for (index in matrix.indices) {
            val stack = matrix[index]
            if (stack == null || stack.isEmpty) continue
            filled++
            if (filled > 2) return null
            when {
                pearl < 0 && stack.type == Material.ENDER_PEARL && !RebarItem.isRebarItem(stack) -> pearl = index
                // 切割刀与末影珍珠必须各占一格；异常的多重堆叠（正常不可能，最大堆叠 1）不处理。
                cutter < 0 && stack.amount == 1 && GlassCutterItem.isCutter(stack) -> cutter = index
                else -> return null
            }
        }
        if (pearl < 0 || cutter < 0) return null
        return Slots(pearl, cutter)
    }

    private data class Slots(val pearl: Int, val cutter: Int)

    private fun giveOrDrop(player: Player, stack: ItemStack) {
        val leftovers = player.inventory.addItem(stack)
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    /** 判断玩家背包能否完整容纳 [stack]（不实际放入，参照 CastleDoorRecipeListener）。 */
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

    private fun playBreakSound(player: Player) {
        player.world.playSound(player.location, Sound.ENTITY_ITEM_BREAK, SoundCategory.PLAYERS, 1.0f, 1.0f)
    }
}

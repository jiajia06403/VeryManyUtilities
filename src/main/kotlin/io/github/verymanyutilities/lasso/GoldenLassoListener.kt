package io.github.verymanyutilities.lasso

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.PrepareAnvilEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.util.Locale

/**
 * 黄金套索的合成台随机命名与铁砧改名同步。
 *
 * 合成台（3×3，仅一格非空）：
 * - 放的是「装有生物、尚未命名」的黄金套索 → 结果槽给出一个随机命名后的副本
 *   （随机名同时写入 `LASSO_NAME` / `LASSO_NAMED=1` / `CUSTOM_NAME`，名字池按玩家客户端语言选）；
 * - 已经命名过（`LASSO_NAMED == 1` 或带 `CUSTOM_NAME`）→ 结果槽置空，禁止再次随机命名（铁砧仍可改名）；
 * - 空格 / 空套索 / 其它摆放 → 不产出，也不改默认结果。
 *
 * 关于「拿走结果」：本服务端版本（Paper 26.3）的合成结果槽在没有匹配配方时，原版 `ResultSlot.onTake`
 * 会把合成格里的物品当作「剩余材料」原样放回，同时把结果槽的东西交给玩家——也就是说，单格套索这种
 * 「插件在 PrepareItemCraftEvent 里手动塞结果」的伪配方如果放任原版处理，会复制套索。
 * 因此实际交付由 [onResultClick] 完成：取消原版点击，手动消耗合成格里的那一枚套索并把命名后的结果放到光标上。
 * 也因为此时 `CraftingInventory.getRecipe()` 为 null，服务端不会为它触发 `CraftItemEvent`，
 * [onCraft] 只是保留给「将来有真实配方参与」时的保险。
 */
object GoldenLassoListener : Listener {

    /** 注册 / 重复注册（先反注册，避免重载时监听器叠加）。 */
    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    // ---- 合成台：显示随机命名后的结果 ----

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        val matrix = event.inventory.matrix
        if (matrix.size != 9) return
        val single = singleItem(matrix) ?: return
        // 只接管「单格且是装有生物的黄金套索」这一种摆放；其余摆放（包括 3×3 正常合成黄金套索）不碰。
        if (!GoldenLassoItem.isLasso(single) || !GoldenLassoItem.hasEntity(single)) return

        if (GoldenLassoItem.isNamed(single)) {
            // 已命名过：不能再通过合成台改名。
            event.inventory.result = null
            return
        }

        val player = event.view.player as? Player
        val locale = player?.locale() ?: Locale.ENGLISH
        val result = single.clone()
        GoldenLassoItem.applyRandomName(result, GoldenLassoNames.randomName(locale))
        event.inventory.result = result
    }

    // ---- 合成台：禁止 shift 批量合成 ----

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val matrix = event.inventory.matrix
        if (matrix.size != 9) return
        val single = singleItem(matrix) ?: return
        if (!GoldenLassoItem.isLasso(single) || !GoldenLassoItem.hasEntity(single)) return
        if (event.isShiftClick) event.isCancelled = true
    }

    // ---- 合成台：拿走随机命名后的结果（见类注释：替代原版 ResultSlot.onTake，避免复制） ----

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onResultClick(event: InventoryClickEvent) {
        // 合成界面的结果槽 rawSlot 恒为 0。
        if (event.rawSlot != 0) return
        val crafting = event.view.topInventory as? CraftingInventory ?: return
        val matrix = crafting.matrix
        // 只处理 3×3 合成台（玩家背包里的 2×2 合成格矩阵长度是 4）。
        if (matrix.size != 9) return
        val (slot, single) = singleSlot(matrix) ?: return
        if (!GoldenLassoItem.isLasso(single) || !GoldenLassoItem.hasEntity(single) || GoldenLassoItem.isNamed(single)) return

        // 结果槽里应当是 onPrepareCraft 放入的「已命名 + 装有生物」的套索副本。
        val result = event.currentItem ?: return
        if (result.isEmpty) return
        if (!GoldenLassoItem.isLasso(result) || !GoldenLassoItem.hasEntity(result) || !GoldenLassoItem.isNamed(result)) return

        // 从这里开始由本监听接管：先取消原版处理（阻止原版把合成格里的套索“返还”而复制）。
        event.isCancelled = true

        // 禁止 shift 批量合成：取消但不产出。
        if (event.isShiftClick) return

        // 只支持普通的左键 / 右键拿起（结果数量为 1）；其它点击方式（数字键、丢弃键、副手交换、双击等）一律取消且不产出，
        // 宁可不便也不留下复制漏洞。光标非空时同样不处理，避免吞掉玩家光标上的物品。
        val click = event.click
        if (click != ClickType.LEFT && click != ClickType.RIGHT) return
        val cursor = event.cursor
        if (cursor != null && !cursor.isEmpty) return
        val player = event.whoClicked as? Player ?: return

        val give = result.clone()
        // 消耗合成格里的那一枚套索（写入 matrix 会触发合成格重算，结果槽随之变空）。
        val remaining = arrayOfNulls<ItemStack>(matrix.size)
        for (i in matrix.indices) {
            if (i != slot) remaining[i] = matrix[i]
        }
        crafting.matrix = remaining
        // 把随机命名后的套索交到玩家光标上（与点击结果槽的原版效果一致；服务端随后会同步光标与各槽位）。
        player.setItemOnCursor(give)
    }

    // ---- 铁砧：改名后同步 LASSO_NAME / LASSO_NAMED 并重建 lore ----

    /**
     * 不拦截原版铁砧，只在原版算出结果之后（[EventPriority.HIGH]，晚于 Rebar 在 LOWEST 的校验）把结果里的
     * `CUSTOM_NAME` 同步进 PDC 并重建 lore：
     * - 结果带名字 → `LASSO_NAME = 名字`、`LASSO_NAMED = 1`，lore 追加「名字」行；
     * - 结果没有名字但原套索本已命名（玩家清空了铁砧名字框）→ 清掉 `LASSO_NAME`、`LASSO_NAMED = 0`。
     *
     * 只在「左侧是装有生物的套索、右侧没有材料」（纯改名）时生效；不改 `CUSTOM_NAME` 本身（原版已经写好）。
     */
    @EventHandler(priority = EventPriority.HIGH)
    fun onPrepareAnvil(event: PrepareAnvilEvent) {
        val inventory = event.inventory
        val first = inventory.firstItem ?: return
        if (!GoldenLassoItem.isLasso(first) || !GoldenLassoItem.hasEntity(first)) return
        val second = inventory.secondItem
        if (second != null && !second.isEmpty) return

        // 已被更早的监听器拦下（结果为 null）时不处理。
        val result = event.result ?: return
        if (!GoldenLassoItem.isLasso(result)) return

        val newName = GoldenLassoItem.customNameText(result)
        val wasNamed = GoldenLassoItem.isNamed(first)
        if (newName == null && !wasNamed) return

        val updated = result.clone()
        GoldenLassoItem.applyAnvilName(updated, newName)
        event.result = updated
    }

    /** 3×3 合成格中仅有一格非空时返回该物品，否则返回 null。 */
    private fun singleItem(matrix: Array<ItemStack?>): ItemStack? = singleSlot(matrix)?.second

    /** 3×3 合成格中仅有一格非空时返回「槽位下标 to 物品」，否则返回 null。 */
    private fun singleSlot(matrix: Array<ItemStack?>): Pair<Int, ItemStack>? {
        var found: Pair<Int, ItemStack>? = null
        for (index in matrix.indices) {
            val stack = matrix[index]
            if (stack == null || stack.isEmpty) continue
            if (found != null) return null
            found = index to stack
        }
        return found
    }
}

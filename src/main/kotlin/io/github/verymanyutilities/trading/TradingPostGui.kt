package io.github.verymanyutilities.trading

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.formatNumber
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemLore
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import xyz.xenondevs.invui.gui.Gui
import xyz.xenondevs.invui.item.Item
import xyz.xenondevs.invui.window.Window
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 贸易站界面管理：每个打开界面的玩家持有一个独立的 [TradingPostSession]，
 * 这样价格折扣（声望 / 英雄效果）、排序、筛选与翻页状态都按玩家隔离。
 *
 * 刷新策略：
 * - 周期性任务按配置间隔同步所有打开中的界面（覆盖英雄效果消失、声望变化、村民走进/走出范围等无事件的变化）；
 * - 村民死亡、职业变化、获得/补充报价、被转换或任意玩家交易时由事件立即标脏，下一 tick 合并刷新；
 * - 同一 tick 内多个界面共享一次方块扫描缓存。
 */
internal object TradingPostGui {

    private val sessions: MutableSet<TradingPostSession> =
        Collections.newSetFromMap(ConcurrentHashMap())

    private val dirtyWorlds = HashSet<UUID>()
    private var refreshTask: BukkitTask? = null
    private var dirtyTask: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        val interval = TradingPostConfig.settings.refreshIntervalTicks.toLong()
        refreshTask?.cancel()
        refreshTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable { syncAll() }, interval, interval)
    }

    fun shutdown() {
        refreshTask?.cancel()
        refreshTask = null
        dirtyTask?.cancel()
        dirtyTask = null
        dirtyWorlds.clear()
        for (session in sessions.toList()) runCatching { session.close() }
        sessions.clear()
    }

    /** 周期同步：间隔由 `trading_post.yml` 的 `refresh-interval-ticks` 控制。 */
    private fun syncAll() {
        if (sessions.isEmpty()) return
        for (session in sessions.toList()) session.syncFromWorld()
    }

    fun open(player: Player, block: TradingPostBlock) {
        val session = TradingPostSession(player, block.block)
        sessions.add(session)
        session.open()
    }

    /** 方块被破坏或区块卸载时关闭所有查看该方块的界面。 */
    fun closeFor(block: Block) {
        sessions.filter { it.block == block }.forEach { it.close() }
    }

    fun onClosed(session: TradingPostSession) {
        sessions.remove(session)
    }

    /** 村民 / 交易数据变化：清除该世界扫描缓存，并在下一 tick 合并刷新该世界所有已打开界面。 */
    fun markWorldDirty(world: World) {
        if (sessions.isEmpty()) return
        TradingPostManager.invalidateWorld(world)
        dirtyWorlds.add(world.uid)
        if (dirtyTask != null) return
        val plugin = VeryManyUtilitiesAddon.instance
        dirtyTask = plugin.server.scheduler.runTask(plugin, Runnable {
            dirtyTask = null
            if (dirtyWorlds.isEmpty()) return@Runnable
            val worlds = HashSet(dirtyWorlds)
            dirtyWorlds.clear()
            if (sessions.isEmpty()) return@Runnable
            for (session in sessions.toList()) {
                if (session.block.world.uid in worlds) session.syncFromWorld()
            }
        })
    }
}

/** 底部排序按钮可切换的排序方式。 */
private enum class SortMode(val messageKey: String) {
    DEFAULT("sort.mode.default"),
    PRICE("sort.mode.price"),
    STOCK("sort.mode.stock"),
    DISTANCE("sort.mode.distance"),
    VILLAGER("sort.mode.villager"),
}

/** 底部筛选按钮可切换的筛选条件。 */
private enum class FilterMode(val messageKey: String) {
    ALL("filter.mode.all"),
    HIDE_SOLD_OUT("filter.mode.hide_sold_out"),
    ONLY_SOLD_OUT("filter.mode.only_sold_out"),
}

/** 列表条目图标展示的是输出产物还是第一份需求材料。 */
private enum class DisplayMode(val messageKey: String) {
    RESULT("display.mode.result"),
    COST("display.mode.cost"),
}

/** 按右键条目设置的「只看该物品」筛选：匹配字段取决于设置时的列表显示模式。 */
private data class ItemFilter(val mode: DisplayMode, val item: ItemStack)

/**
 * 单个玩家的贸易站窗口：
 * - 6 行箱子界面，前 5 行（45 格）每格一条交易，最后一行放翻页、排序、筛选、刷新与概览按钮；
 * - 排序顺序在开启界面或手动切换排序 / 刷新时确定，交易后只按原顺序更新价格、次数与等级，
 *   条目不会跳动重排；村民升级解锁的新报价追加到末尾；
 * - 筛选只影响展示集合（全部 / 隐藏已售罄 / 只看已售罄），不改变底层排序。
 */
internal class TradingPostSession(
    private val player: Player,
    val block: Block,
) {

    private val gui: Gui = Gui.empty(WIDTH, HEIGHT)

    private val window: Window = Window.builder()
        .setUpperGui(gui)
        .setTitle(render("gui.title"))
        .setViewer(player)
        .addCloseHandler { _ -> TradingPostGui.onClosed(this) }
        .build()

    /** 默认顺序（村民由近到远、报价原顺序）的全部条目，交易后只在原位更新并追加新报价。 */
    private var entries: List<TradeEntry> = emptyList()

    /** 当前展示顺序（开启界面或切换排序 / 刷新时确定，交易不会改变它）。 */
    private var order: List<TradeOfferKey> = emptyList()

    private var sortMode: SortMode = SortMode.DEFAULT
    private var filterMode: FilterMode = FilterMode.ALL
    private var displayMode: DisplayMode = DisplayMode.RESULT
    private var itemFilter: ItemFilter? = null
    private var page: Int = 0

    fun open() {
        reloadEntries()
        window.open()
    }

    fun close() {
        window.close()
    }

    /** 首次打开 / 手动刷新时：强制重新扫描并按当前排序方式生成展示顺序。 */
    private fun reloadEntries() {
        entries = TradingPostManager.buildEntries(player, block, forceRescan = true)
        order = sortedOrder()
        render()
    }

    /**
     * 周期性 / 事件驱动的后台同步：按原顺序合并最新数据；
     * 若条目内容没有实质变化（忽略仅距离变化）则跳过重绘，避免闪烁与无谓开销。
     */
    fun syncFromWorld() {
        if (!player.isOnline) {
            close()
            return
        }
        val fresh = TradingPostManager.buildEntries(player, block)
        val merged = TradingPostManager.mergeEntries(entries, fresh)
        if (sameEntries(entries, merged)) return
        entries = merged
        val byKey = merged.associateBy { it.key }
        val mergedOrder = ArrayList<TradeOfferKey>(merged.size)
        val seen = HashSet<TradeOfferKey>()
        for (key in order) {
            if (byKey.containsKey(key) && seen.add(key)) mergedOrder.add(key)
        }
        for (entry in merged) {
            if (seen.add(entry.key)) mergedOrder.add(entry.key)
        }
        order = mergedOrder
        render()
    }

    /** 比较两份条目是否实质相同（不比较仅影响排序的村民距离，避免村民走动导致无谓重绘）。 */
    private fun sameEntries(a: List<TradeEntry>, b: List<TradeEntry>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        val mapA = a.associateBy { it.key }
        val mapB = b.associateBy { it.key }
        if (mapA.keys != mapB.keys) return false
        for ((key, old) in mapA) {
            val new = mapB[key] ?: return false
            if (old.result != new.result ||
                old.baseCostA != new.baseCostA ||
                old.costA != new.costA ||
                old.costB != new.costB ||
                old.uses != new.uses ||
                old.maxUses != new.maxUses ||
                old.villagerName != new.villagerName ||
                old.level != new.level ||
                old.villagerExperience != new.villagerExperience ||
                old.available != new.available
            ) {
                return false
            }
        }
        return true
    }

    /** 仅按当前数据重绘界面（翻页、切换筛选时调用，不重新扫描村民）。 */
    private fun render() {
        val visible = visibleEntries()
        val pages = pageCount(visible)
        page = page.coerceIn(0, pages - 1)

        for (slot in 0 until WIDTH * HEIGHT) gui.setItem(slot, null)

        val start = page * PAGE_SIZE
        for (offset in 0 until PAGE_SIZE) {
            val entry = visible.getOrNull(start + offset) ?: break
            gui.setItem(offset, entryItem(entry))
        }

        if (visible.isEmpty()) {
            gui.setItem(EMPTY_SLOT, if (entries.isEmpty()) emptyItem() else filteredEmptyItem())
        } else {
            if (page > 0) gui.setItem(PREV_SLOT, navItem(previous = true))
            if (page < pages - 1) gui.setItem(NEXT_SLOT, navItem(previous = false))
        }
        gui.setItem(SORT_SLOT, sortItem())
        gui.setItem(FILTER_SLOT, filterItem())
        gui.setItem(REFRESH_SLOT, refreshItem())
        gui.setItem(DISPLAY_SLOT, displayItem())
        itemFilter?.let { gui.setItem(ITEM_FILTER_SLOT, itemFilterControl(it)) }
        gui.setItem(INFO_SLOT, infoItem(visible, pages))
    }

    // ---- 排序 / 筛选 ----

    /**
     * 按当前排序方式基于 [entries] 计算展示顺序；数据相同时保持默认顺序（稳定排序）。
     * 默认按「物品类型 → 价格 → 库存（剩余次数降序）→ 村民距离」排序；
     * 其余方式各以一项优先（村民等级按等级降序、同等级按经验降序），并沿用同一组后续依据。
     */
    private fun sortedOrder(): List<TradeOfferKey> {
        val byItem = Comparator<TradeEntry> { a, b -> sortName(a).compareTo(sortName(b)) }
        val byPrice = Comparator<TradeEntry> { a, b -> a.costA.amount.compareTo(b.costA.amount) }
            .thenBy { it.costB?.amount ?: 0 }
        val byStock = Comparator<TradeEntry> { a, b -> (b.maxUses - b.uses).compareTo(a.maxUses - a.uses) }
        val byDistance = Comparator<TradeEntry> { a, b -> a.distance.compareTo(b.distance) }
        val byVillager = Comparator<TradeEntry> { a, b -> b.level.compareTo(a.level) }
            .thenByDescending { it.villagerExperience }
        val comparator = when (sortMode) {
            SortMode.DEFAULT -> byItem.then(byPrice).then(byStock).then(byDistance)
            SortMode.PRICE -> byPrice.then(byItem).then(byStock).then(byDistance)
            SortMode.STOCK -> byStock.then(byItem).then(byPrice).then(byDistance)
            SortMode.DISTANCE -> byDistance.then(byItem).then(byPrice).then(byStock)
            SortMode.VILLAGER -> byVillager.then(byItem).then(byPrice).then(byStock).then(byDistance)
        }
        // 已不可用的旧交易手动切换排序时统一排到最后（自动刷新不会改变顺序）。
        val (available, unavailable) = entries.partition { it.available }
        val sorted = available.sortedWith(comparator).map { it.key }
        return sorted + unavailable.map { it.key }
    }

    /** 按玩家语言渲染后的物品名称文本，用于名称排序。 */
    private fun sortName(entry: TradeEntry): String =
        PlainTextComponentSerializer.plainText()
            .serialize(GlobalTranslator.render(entry.result.displayName(), player.locale()))
            .lowercase()

    /** 当前筛选条件（物品筛选 + 售罄筛选）下要展示的条目（保持 [order] 的顺序）。 */
    private fun visibleEntries(): List<TradeEntry> {
        val byKey = entries.associateBy { it.key }
        return order.mapNotNull { key ->
            val entry = byKey[key] ?: return@mapNotNull null
            if (matchesFilters(entry)) entry else null
        }
    }

    private fun matchesFilters(entry: TradeEntry): Boolean {
        val item = itemFilter
        if (item != null) {
            val target = when (item.mode) {
                DisplayMode.RESULT -> entry.result
                DisplayMode.COST -> entry.costA
            }
            // 按物品类型筛选：例如右键附魔书时显示所有附魔书，不限于同一种附魔。
            if (!matchesItemType(item.item, target)) return false
        }
        return when (filterMode) {
            FilterMode.ALL -> true
            FilterMode.HIDE_SOLD_OUT -> !entry.soldOut
            FilterMode.ONLY_SOLD_OUT -> entry.soldOut
        }
    }

    private fun pageCount(entries: List<TradeEntry>): Int = maxOf(1, (entries.size + PAGE_SIZE - 1) / PAGE_SIZE)

    // ---- 交易条目 ----

    private fun entryItem(entry: TradeEntry): Item {
        val display = entryDisplay(entry)
        return Item.builder()
            .setItemProvider(display)
            .addClickHandler { _, click ->
                if (!entry.available) {
                    val clickType = click.clickType()
                    if (clickType == ClickType.LEFT || clickType == ClickType.SHIFT_LEFT) {
                        click.player().sendActionBar(message("entry.unavailable.click"))
                    }
                    return@addClickHandler
                }
                when (click.clickType()) {
                    ClickType.LEFT -> handleTrade(click.player(), entry, repeat = false)
                    ClickType.SHIFT_LEFT -> handleTrade(click.player(), entry, repeat = true)
                    ClickType.RIGHT -> setItemFilter(click.player(), entry)
                    else -> Unit
                }
            }
            .build()
    }

    /**
     * 条目图标：按 [displayMode] 显示输出产物或第一份需求材料（折算后实际数量）；
     * 在原有 lore 之后追加村民、价格、次数与操作提示；已售罄条目名称与文本标红。
     */
    private fun entryDisplay(entry: TradeEntry): ItemStack {
        if (!entry.available) return unavailableDisplay(entry)
        val showingCost = displayMode == DisplayMode.COST
        val stack = (if (showingCost) entry.costA else entry.result).clone()
        val existing = stack.getData(DataComponentTypes.LORE)?.lines() ?: emptyList()
        val lines = ArrayList<ComponentLike>()
        lines.addAll(existing)
        if (existing.isNotEmpty()) lines.add(Component.empty())
        val soldOut = entry.soldOut
        lines.add(
            redIfSoldOut(
                soldOut,
                message(
                    "entry.villager",
                    RebarArgument.of("villager", entry.villagerName),
                    RebarArgument.of("level", entry.level),
                ),
            )
        )
        if (showingCost) {
            lines.add(
                redIfSoldOut(
                    soldOut,
                    message(
                        "entry.result",
                        RebarArgument.of("amount", entry.result.amount),
                        RebarArgument.of("item", entry.result.displayName()),
                    ),
                )
            )
        }
        lines.add(redIfSoldOut(soldOut, message("entry.cost", RebarArgument.of("cost", costText(entry)))))
        lines.add(
            redIfSoldOut(
                soldOut,
                message(
                    "entry.uses",
                    RebarArgument.of("uses", entry.uses),
                    RebarArgument.of("max_uses", entry.maxUses),
                ),
            )
        )
        lines.add(message(if (soldOut) "entry.sold_out" else "entry.click"))
        if (soldOut) {
            stack.setData(DataComponentTypes.CUSTOM_NAME, stack.displayName().color(NamedTextColor.RED))
        }
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines))
        return stack
    }

    /** 已不可用的旧交易：保留原位置，使用屏障外观占位并展示原交易信息。 */
    private fun unavailableDisplay(entry: TradeEntry): ItemStack =
        buildStack(
            Material.BARRIER,
            message("entry.unavailable.name"),
            listOf(
                message(
                    "entry.villager",
                    RebarArgument.of("villager", entry.villagerName),
                    RebarArgument.of("level", entry.level),
                ),
                message("entry.unavailable.original", RebarArgument.of("item", entry.result.displayName())),
                message("entry.unavailable.lore"),
                message("entry.unavailable.click"),
            ),
        )

    private fun redIfSoldOut(soldOut: Boolean, component: Component): Component =
        if (soldOut) component.color(NamedTextColor.RED) else component

    private fun costText(entry: TradeEntry): Component {
        val first = formatCost(entry.costA)
        val second = entry.costB ?: return first
        return first.append(message("entry.cost_separator")).append(formatCost(second))
    }

    private fun formatCost(stack: ItemStack): Component =
        message(
            "entry.cost_format",
            RebarArgument.of("amount", stack.amount),
            RebarArgument.of("item", stack.displayName()),
        )

    private fun handleTrade(clicker: Player, entry: TradeEntry, repeat: Boolean) {
        if (clicker != player) return
        if (!repeat) {
            when (val outcome = TradingPostManager.executeTrade(player, block, entry)) {
                TradeOutcome.SUCCESS -> refreshAfterTrade()
                TradeOutcome.TOO_FAR -> {
                    player.sendActionBar(message("too_far"))
                    close()
                }
                // 被其它插件取消：由拦截方负责提示，这里不打扰玩家。
                TradeOutcome.CANCELLED -> Unit
                else -> {
                    outcome.messageKey?.let { player.sendActionBar(message(it)) }
                    refreshAfterTrade()
                }
            }
            return
        }

        // Shift+左键：连续交易直到材料不足、售罄、报价变化或被其它插件取消。
        var count = 0
        var outcome = TradeOutcome.SUCCESS
        while (count < MAX_REPEAT_TRADES) {
            outcome = TradingPostManager.executeTrade(player, block, entry)
            if (outcome != TradeOutcome.SUCCESS) break
            count++
        }
        when (outcome) {
            TradeOutcome.TOO_FAR -> {
                if (count > 0) refreshAfterTrade()
                player.sendActionBar(message("too_far"))
                close()
            }
            TradeOutcome.CANCELLED -> if (count > 0) refreshAfterTrade()
            TradeOutcome.SUCCESS -> {
                // 达到单次连续交易上限
                refreshAfterTrade()
                player.sendActionBar(message("repeat.done", RebarArgument.of("count", count)))
            }
            else -> {
                refreshAfterTrade()
                if (count > 0) {
                    player.sendActionBar(message("repeat.done", RebarArgument.of("count", count)))
                } else {
                    outcome.messageKey?.let { player.sendActionBar(message(it)) }
                }
            }
        }
    }

    /** 右键条目：只看该条目当前展示的物品（输出产物或第一份需求材料，取决于列表显示模式）。 */
    private fun setItemFilter(clicker: Player, entry: TradeEntry) {
        if (clicker != player) return
        val mode = displayMode
        val item = when (mode) {
            DisplayMode.RESULT -> entry.result.clone()
            DisplayMode.COST -> entry.costA.clone()
        }.apply { amount = 1 }
        itemFilter = ItemFilter(mode, item)
        page = 0
        render()
        player.sendActionBar(
            message(
                "item_filter.set",
                RebarArgument.of("kind", message(mode.messageKey)),
                RebarArgument.of("item", item.displayName()),
            )
        )
    }

    private fun clearItemFilter() {
        if (itemFilter == null) return
        itemFilter = null
        page = 0
        render()
    }

    /**
     * 交易后的刷新：沿用既有展示顺序，只更新价格 / 次数 / 等级等数据，不重新排序；
     * 升级解锁的新报价追加到末尾，消失的村民或报价被移除。
     */
    private fun refreshAfterTrade() {
        val previousOrder = order
        entries = TradingPostManager.refreshEntries(player, block, entries)
        val byKey = entries.associateBy { it.key }
        val merged = ArrayList<TradeOfferKey>(entries.size)
        val seen = HashSet<TradeOfferKey>()
        for (key in previousOrder) {
            if (key in byKey && seen.add(key)) merged.add(key)
        }
        for (entry in entries) {
            if (seen.add(entry.key)) merged.add(entry.key)
        }
        order = merged
        render()
    }

    // ---- 辅助按钮 ----

    private fun emptyItem(): Item =
        Item.simple(
            buildStack(
                Material.VILLAGER_SPAWN_EGG,
                message("empty.name"),
                listOf(message("empty.lore", RebarArgument.of("radius", formatNumber(TradingPostConfig.settings.radius)))),
            )
        )

    private fun filteredEmptyItem(): Item =
        Item.simple(
            buildStack(
                Material.BARRIER,
                message("empty.filtered.name"),
                listOf(message("empty.filtered.lore")),
            )
        )

    private fun infoItem(visible: List<TradeEntry>, pages: Int): Item {
        val villagers = visible.map { it.villagerUuid }.distinct().size
        val lore = ArrayList<Component>()
        lore.add(
            message(
                "gui.summary",
                RebarArgument.of("trades", visible.size),
                RebarArgument.of("villagers", villagers),
            )
        )
        itemFilter?.let { filter ->
            lore.add(
                message(
                    "gui.item_filter",
                    RebarArgument.of("kind", message(filter.mode.messageKey)),
                    RebarArgument.of("item", filter.item.displayName()),
                )
            )
        }
        if (filterMode != FilterMode.ALL) {
            lore.add(message("gui.filtered", RebarArgument.of("shown", visible.size), RebarArgument.of("total", entries.size)))
        }
        lore.add(message("gui.hint"))
        return Item.simple(
            buildStack(
                Material.PAPER,
                message("gui.page", RebarArgument.of("page", page + 1), RebarArgument.of("pages", pages)),
                lore,
            )
        )
    }

    private fun navItem(previous: Boolean): Item {
        val stack = buildStack(Material.ARROW, message(if (previous) "gui.prev" else "gui.next"), emptyList())
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, _ ->
                page += if (previous) -1 else 1
                render()
            }
            .build()
    }

    private fun sortItem(): Item {
        val stack = buildStack(
            Material.COMPARATOR,
            message("sort.name"),
            listOf(
                message("sort.current", RebarArgument.of("mode", message(sortMode.messageKey))),
                message("sort.hint"),
            ),
        )
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, _ ->
                sortMode = SortMode.entries[(sortMode.ordinal + 1) % SortMode.entries.size]
                order = sortedOrder()
                page = 0
                render()
            }
            .build()
    }

    private fun filterItem(): Item {
        val stack = buildStack(
            Material.HOPPER,
            message("filter.name"),
            listOf(
                message("filter.current", RebarArgument.of("mode", message(filterMode.messageKey))),
                message("filter.hint"),
            ),
        )
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, _ ->
                filterMode = FilterMode.entries[(filterMode.ordinal + 1) % FilterMode.entries.size]
                page = 0
                render()
            }
            .build()
    }

    private fun refreshItem(): Item {
        val stack = buildStack(Material.CLOCK, message("refresh.name"), listOf(message("refresh.lore")))
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, _ -> reloadEntries() }
            .build()
    }

    private fun displayItem(): Item {
        val icon = if (displayMode == DisplayMode.RESULT) Material.CHEST else Material.CRAFTING_TABLE
        val stack = buildStack(
            icon,
            message("display.name"),
            listOf(
                message("display.current", RebarArgument.of("mode", message(displayMode.messageKey))),
                message("display.hint"),
            ),
        )
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, _ ->
                displayMode = DisplayMode.entries[(displayMode.ordinal + 1) % DisplayMode.entries.size]
                render()
            }
            .build()
    }

    /** 物品筛选生效时出现在底栏：图标即被筛选的物品，点击取消筛选。 */
    private fun itemFilterControl(filter: ItemFilter): Item {
        val stack = filter.item.clone().apply { amount = 1 }
        val existing = stack.getData(DataComponentTypes.LORE)?.lines() ?: emptyList()
        val lines = ArrayList<ComponentLike>()
        lines.addAll(existing)
        if (existing.isNotEmpty()) lines.add(Component.empty())
        lines.add(
            message(
                "gui.item_filter",
                RebarArgument.of("kind", message(filter.mode.messageKey)),
                RebarArgument.of("item", stack.displayName()),
            )
        )
        lines.add(message("item_filter.clear_hint"))
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines))
        return Item.builder()
            .setItemProvider(stack)
            .addClickHandler { _, click ->
                if (click.clickType() == ClickType.LEFT || click.clickType() == ClickType.RIGHT) clearItemFilter()
            }
            .build()
    }

    private fun buildStack(material: Material, name: Component, lore: List<Component>): ItemStack =
        ItemStack.of(material).apply {
            setData(DataComponentTypes.CUSTOM_NAME, name)
            if (lore.isNotEmpty()) setData(DataComponentTypes.LORE, ItemLore.lore(lore))
        }

    // ---- 文本渲染 ----

    /** 渲染 `message.trading_post.*` 并按玩家语言翻译；物品文本取消默认斜体。 */
    private fun message(key: String, vararg args: RebarArgument): Component =
        render(key, *args).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)

    private fun render(key: String, vararg args: RebarArgument): Component =
        GlobalTranslator.render(
            Component.translatable("verymanyutilities.message.trading_post.$key", *args),
            player.locale(),
        )

    companion object {
        private const val WIDTH = 9
        private const val HEIGHT = 6

        /** 前 5 行共 45 格用于交易条目。 */
        private const val PAGE_SIZE = 45

        /** Shift+左键单次连续交易的最大次数（正常受背包材料与报价次数限制会先停止）。 */
        private const val MAX_REPEAT_TRADES = 4096
        private const val EMPTY_SLOT = 22
        private const val PREV_SLOT = 45
        private const val SORT_SLOT = 46
        private const val FILTER_SLOT = 47
        private const val REFRESH_SLOT = 48
        private const val INFO_SLOT = 49
        private const val DISPLAY_SLOT = 50
        private const val ITEM_FILTER_SLOT = 51
        private const val NEXT_SLOT = 53
    }
}

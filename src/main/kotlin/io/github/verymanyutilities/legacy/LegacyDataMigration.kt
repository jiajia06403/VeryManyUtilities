package io.github.verymanyutilities.legacy

import io.github.pylonmc.rebar.block.BlockStorage
import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.world.ChunkLoadEvent
import org.bukkit.event.world.EntitiesLoadEvent
import io.papermc.paper.persistence.PersistentDataContainerView
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin

/**
 * 0.1.0 的插件名拼写为 `VeryManyUtilites`，所有 Rebar key / PDC 字段因此落在 `verymanyutilites`
 * 命名空间；0.1.1 修正拼写后命名空间变为 `verymanyutilities`，旧存档里的已放置方块（区块 PDC 中的
 * Rebar 方块容器）、掉落物 / 容器 / 背包物品以及玩家研究进度都会因 key 找不到而失效：
 * - 旧方块在区块加载时退化为 `PhantomBlock`，右键没有任何交互（城堡门因此无法打开）；
 * - 旧物品不再被识别为 Rebar 物品，无法使用 / 合成。
 *
 * 这里在数据被读取前把旧命名空间的 key 原地翻译为新命名空间，实现无损迁移：
 * - 方块：在 `ChunkLoadEvent` 的 `LOWEST` 优先级改写区块 PDC，早于 Rebar 的 `NORMAL` 加载监听；
 * - 物品 / 实体：区块实体加载、玩家加入、打开容器时迁移物品 PDC 与实体 PDC；
 * - 研究进度：玩家加入时翻译 `rebar:researches` 列表中的旧 key。
 */
object LegacyDataMigration : Listener {

    private const val LEGACY_NAMESPACE = "verymanyutilites"
    private const val NEW_NAMESPACE = "verymanyutilities"
    private const val REBAR_NAMESPACE = "rebar"

    private val REBAR_BLOCK_KEY = NamespacedKey(REBAR_NAMESPACE, "rebar_block_key")
    private val REBAR_ITEM_KEY = NamespacedKey(REBAR_NAMESPACE, "rebar_item_key")
    private val REBAR_RESEARCHES_KEY = NamespacedKey(REBAR_NAMESPACE, "researches")

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    fun shutdown() {
        HandlerList.unregisterAll(this)
    }

    // ---- 方块 ----

    @EventHandler(priority = EventPriority.LOWEST)
    fun onChunkLoad(event: ChunkLoadEvent) {
        val pdc = event.chunk.persistentDataContainer
        val key = BlockStorage.rebarBlocksKey
        val stored = pdc.get(key) ?: return
        var changed = false
        for (container in stored) {
            if (translateRebarKeyValue(container, REBAR_BLOCK_KEY)) changed = true
            if (migratePdcKeys(container)) changed = true
        }
        if (changed) pdc.set(key, stored)
    }

    // ---- 物品 / 实体 ----

    @EventHandler
    fun onEntitiesLoad(event: EntitiesLoadEvent) {
        for (entity in event.entities) migrateEntity(entity)
    }

    private fun migrateEntity(entity: Entity) {
        if (entity is Player) return
        if (entity is Item) {
            val stack = entity.itemStack
            if (migrateItem(stack)) entity.itemStack = stack
        }
        migratePdcKeys(entity.persistentDataContainer)
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player
        migrateInventory(player.inventory)
        migrateInventory(player.enderChest)
        val cursor = player.itemOnCursor
        if (migrateItem(cursor)) player.setItemOnCursor(cursor)
        migrateResearches(player)
    }

    @EventHandler
    fun onInventoryOpen(event: InventoryOpenEvent) {
        if (event.isCancelled) return
        migrateInventory(event.inventory)
    }

    private fun migrateInventory(inventory: Inventory) {
        for (index in 0 until inventory.size) {
            val stack = inventory.getItem(index) ?: continue
            if (migrateItem(stack)) inventory.setItem(index, stack)
        }
    }

    fun migrateItem(stack: ItemStack?): Boolean {
        if (stack == null || stack.isEmpty) return false
        val pdc = stack.persistentDataContainer
        if (!hasLegacyKeys(pdc)) return false
        return stack.editPersistentDataContainer { editable ->
            translateRebarKeyValue(editable, REBAR_ITEM_KEY)
            migratePdcKeys(editable)
        }
    }

    private fun hasLegacyKeys(pdc: PersistentDataContainerView): Boolean =
        pdc.keys.any { it.namespace == LEGACY_NAMESPACE } ||
            pdc.get(REBAR_ITEM_KEY, PersistentDataType.STRING)?.startsWith("$LEGACY_NAMESPACE:") == true

    // ---- 研究进度 ----

    private fun migrateResearches(player: Player) {
        val pdc = player.persistentDataContainer
        val listType = PersistentDataType.LIST.strings()
        val researches = pdc.get(REBAR_RESEARCHES_KEY, listType) ?: return
        val translated = researches.map { translate(it) ?: it }
        if (translated != researches) {
            pdc.set(REBAR_RESEARCHES_KEY, listType, translated)
        }
    }

    // ---- 通用 PDC key 翻译 ----

    private fun translate(value: String): String? {
        val prefix = "$LEGACY_NAMESPACE:"
        return if (value.startsWith(prefix)) "$NEW_NAMESPACE:${value.removePrefix(prefix)}" else null
    }

    private fun translateRebarKeyValue(pdc: PersistentDataContainer, key: NamespacedKey): Boolean {
        val value = pdc.get(key, PersistentDataType.STRING) ?: return false
        val translated = translate(value) ?: return false
        pdc.set(key, PersistentDataType.STRING, translated)
        return true
    }

    private fun migratePdcKeys(pdc: PersistentDataContainer): Boolean {
        val legacyKeys = pdc.keys.filter { it.namespace == LEGACY_NAMESPACE }
        if (legacyKeys.isEmpty()) return false
        var changed = false
        for (oldKey in legacyKeys) {
            val newKey = NamespacedKey(NEW_NAMESPACE, oldKey.key)
            if (pdc.has(newKey)) {
                // 新 key 已存在（例如迁移后又被写入），保留新值，只删旧键。
                pdc.remove(oldKey)
                changed = true
                continue
            }
            // PDC 不直接暴露 key 的值类型，用 Paper 的 getPrimitiveStorageType 取底层存储类型再读值。
            val type = pdc.getPrimitiveStorageType(oldKey) ?: continue
            if (moveKey(pdc, oldKey, newKey, type)) changed = true
        }
        return changed
    }

    @Suppress("UNCHECKED_CAST")
    private fun moveKey(
        pdc: PersistentDataContainer,
        from: NamespacedKey,
        to: NamespacedKey,
        rawType: PersistentDataType<*, *>,
    ): Boolean {
        val type = rawType as PersistentDataType<Any, Any>
        val value = pdc.get(from, type) ?: return false
        pdc.set(to, type, value)
        pdc.remove(from)
        return true
    }
}

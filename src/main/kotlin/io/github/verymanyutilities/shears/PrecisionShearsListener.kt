package io.github.verymanyutilities.shears

import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Color
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.util.UUID

/**
 * 精密剪刀的方块破坏监听。
 *
 * - 左键：可采集方块强制允许掉落；原版 `ServerPlayerGameMode#destroyBlock` 仅在
 *   `player.hasCorrectToolForDrops` 为真时才调用 `Block#playerDestroy` 生成掉落，而剪刀对
 *   石质方块（`requiresCorrectToolForDrops = true`）不满足该条件，因此这里按掉落表预先算出掉落，
 *   下一 tick 若未收到对应 `BlockDropItemEvent`（或事件里没有掉落物）就由兜底逻辑直接入包 / 掉落。
 * - 掉落物入包：`BlockDropItemEvent` 中把掉落物放进玩家背包，放不下的留在原地。
 * - 冷却：每次实际破坏方块后记录世界 + gameTime（对应原版 `onBlockDestroyed`），供 Shift+右键判定。
 *
 * 耐久说明（重要）：26.3 的 `minecraft:shears` 带有 `minecraft:tool` 组件
 * （`damage_per_block = 1`）。`ServerPlayerGameMode#destroyBlock` 在生存模式下破坏任意
 * 非 `#minecraft:fire` 方块时都会调用 `ItemStack#mineBlock` → `ShearsItem#mineBlock` →
 * `hurtAndBreak(1, player, MAINHAND)`，因此左键与 `Player#breakBlock` 都会自动恰好扣 1 点耐久
 * （创造模式 `abilities.instabuild` 为真时跳过整个掉落 / 扣耐久分支）。本监听器不再手动扣耐久，
 * 避免与上述原版流程重复扣减。
 */
object PrecisionShearsListener : Listener {

    private lateinit var plugin: Plugin

    private data class PendingKey(
        val playerId: UUID,
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    private data class PendingDrops(
        val playerId: UUID,
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
        val originalType: Material,
        val drops: List<ItemStack>,
        /** 保留事件引用，兜底时读取所有监听器处理后的最终取消 / 掉落开关状态。 */
        val breakEvent: BlockBreakEvent,
    )

    private val pending = HashMap<PendingKey, PendingDrops>()

    private val pickupDust = Particle.DustOptions(Color.fromRGB(0xC0, 0x39, 0x2B), 1.0f)

    fun initialize(plugin: Plugin) {
        this.plugin = plugin
        HandlerList.unregisterAll(this)
        pending.clear()
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    private fun key(player: Player, block: org.bukkit.block.Block): PendingKey =
        PendingKey(player.uniqueId, block.world.uid, block.x, block.y, block.z)

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val player = event.player
        val tool = player.inventory.itemInMainHand
        if (!PrecisionShearsRules.isPrecisionShears(tool)) return
        // 创造模式：原版不扣耐久、不掉落；不进入本机制。
        if (player.gameMode == GameMode.CREATIVE) return
        val block = event.block
        if (!PrecisionShearsRules.canHarvest(block)) return

        // 确保即使原版认为工具不适配（例如剪刀挖石头）也允许掉落。
        event.isDropItems = true

        // 按当前工具（保留时运 / 精准采集附魔效果）计算掉落表结果，暂存待兜底。
        val drops = block.getDrops(tool, player)
            .filter { !it.isEmpty && it.amount > 0 }
            .map { it.clone() }
        if (drops.isEmpty()) return

        val key = key(player, block)
        pending[key] = PendingDrops(
            playerId = player.uniqueId,
            worldId = block.world.uid,
            x = block.x,
            y = block.y,
            z = block.z,
            originalType = block.type,
            drops = drops,
            breakEvent = event,
        )
        plugin.server.scheduler.runTaskLater(plugin, Runnable { deliverFallback(key) }, 1L)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockBreakMonitor(event: BlockBreakEvent) {
        val player = event.player
        val tool = player.inventory.itemInMainHand
        if (!PrecisionShearsRules.isPrecisionShears(tool)) return
        // 每次实际破坏方块后记录冷却（对应原版 onBlockDestroyed），Shift+右键与后续逻辑共用。
        PrecisionShearsRules.markUsed(tool, player.world)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockDropItem(event: BlockDropItemEvent) {
        val player = event.player
        val tool = player.inventory.itemInMainHand
        if (!PrecisionShearsRules.isPrecisionShears(tool)) return
        if (!PrecisionShearsRules.canHarvest(event.blockState.type)) return

        val key = key(player, event.block)
        if (event.isCancelled) {
            // 其他插件取消了掉落物生成（Paper 会清除这些实体）：不再由兜底逻辑补发。
            pending.remove(key)
            return
        }
        if (event.items.isEmpty()) {
            // 原版没有生成掉落物（例如剪刀对石质方块不满足 isCorrectForDrops）：
            // 保留 pending，由下一 tick 的兜底逻辑按掉落表发放。
            return
        }
        pending.remove(key)
        absorbDroppedItems(player, event.items)
    }

    /**
     * 把 BlockDropItemEvent 中的掉落物尽量加入玩家背包；放不下的保留在事件列表中，
     * 事件结束后由服务端照常在原地生成掉落物实体。
     */
    private fun absorbDroppedItems(player: Player, items: MutableList<Item>) {
        val iterator = items.iterator()
        var absorbedAny = false
        while (iterator.hasNext()) {
            val item = iterator.next()
            val stack = item.itemStack
            if (stack.isEmpty) {
                iterator.remove()
                continue
            }
            val before = stack.amount
            val leftover = player.inventory.addItem(stack.clone())
            val remaining = leftover.values.sumOf { it.amount }
            // 一个都放不下：保留原掉落物实体。
            if (remaining >= before) continue

            absorbedAny = true
            val location = item.location.clone()
            if (remaining <= 0) {
                // 事件触发时掉落物实体尚未真正加入世界（Paper 先捕获、事件结束后再生成），
                // 直接从事件列表移除即可阻止生成；不要在这里调用 item.remove()，
                // 否则其 isValid 仍为 false，事件结束后仍可能被重新加入世界。
                iterator.remove()
            } else {
                item.itemStack = leftover.values.first()
            }
            spawnPickupDust(location)
        }
        if (absorbedAny) {
            // 与 ExU 原版一致，吸收时在附近补一圈红色粉末粒子。
            spawnPickupDust(player.location.add(0.0, 1.0, 0.0))
        }
    }

    /** 下一 tick 的兜底发放：仅在方块确实被破坏且事件最终允许掉落时执行。 */
    private fun deliverFallback(key: PendingKey) {
        val record = pending.remove(key) ?: return
        if (record.breakEvent.isCancelled || !record.breakEvent.isDropItems) return
        val world = plugin.server.getWorld(record.worldId) ?: return
        val block = world.getBlockAt(record.x, record.y, record.z)
        // 方块类型未变化（破坏被取消 / 未成功）：不补发。
        if (block.type == record.originalType) return

        val location = Location(world, record.x + 0.5, record.y + 0.5, record.z + 0.5)
        val player = plugin.server.getPlayer(record.playerId)
        if (player == null || !player.isOnline) {
            record.drops.forEach { drop -> world.dropItemNaturally(location, drop) }
            return
        }
        deliverToInventory(player, location, record.drops)
    }

    /** 掉落表结果直接入包；背包放不下的部分照常掉落在方块位置。 */
    private fun deliverToInventory(player: Player, location: Location, drops: List<ItemStack>) {
        var added = false
        for (stack in drops) {
            if (stack.isEmpty) continue
            val leftover = player.inventory.addItem(stack.clone())
            leftover.values.forEach { over ->
                location.world?.dropItemNaturally(location, over)
            }
            added = true
        }
        if (added) spawnPickupDust(location)
    }

    private fun spawnPickupDust(location: Location) {
        location.world?.spawnParticle(
            Particle.DUST,
            location.clone().add(0.0, 0.15, 0.0),
            6,
            0.25,
            0.25,
            0.25,
            0.0,
            pickupDust,
        )
    }
}

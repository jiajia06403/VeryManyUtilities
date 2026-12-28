package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.CreatureSpawnEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

/**
 * 商人地毯管理器（移植自 Utilitarian `NoSolicitingModule` + `EventHandler#isTraderTurnedAway`）。
 *
 * 原模组通过自定义 POI 搜索附近商人地毯；Paper 无法注册自定义 POI，这里沿用
 * [io.github.verymanyutilities.snad.SnadManager] 的方案：由 Rebar 放置 / 加载 / 破坏 / 卸载事件
 * 维护已加载商人地毯的 16×16 区块索引，生成时按距离平方寻找最近地毯。
 *
 * 行为：
 * - 流浪商人（[EntityType.WANDERING_TRADER]）与商队羊驼（[EntityType.TRADER_LLAMA]）生成时，
 *   在 `chunk-range × 16` 格内寻找最近的商人地毯，将其传送到地毯底部中心；
 * - 命中陷阱地毯时按原版 `entity.kill()` 语义用 [DamageType.GENERIC_KILL] 立即击杀；
 * - 从磁盘加载的已有实体不会触发 [CreatureSpawnEvent]，因此不会重复重定向。
 */
object TraderCarpetManager : Listener {

    /** 已加载商人地毯坐标（[worldId] 使用世界 UID，避免持有 World 引用导致泄漏）。 */
    private data class CarpetPoint(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
        val trapped: Boolean,
    )

    /** 16×16 区块键。 */
    private data class ChunkKey(
        val worldId: UUID,
        val x: Int,
        val z: Int,
    )

    private val carpets = ConcurrentHashMap<ChunkKey, MutableSet<CarpetPoint>>()

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        carpets.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 补登记：插件重载时世界中可能已有加载好的地毯，不会再触发加载事件。
        runCatching {
            BlockStorage.getByType(TraderCarpetBlock::class.java).forEach { register(it.block, trapped = false) }
            BlockStorage.getByType(TrappedTraderCarpetBlock::class.java).forEach { register(it.block, trapped = true) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的商人地毯失败: ${error.message}")
        }
    }

    fun shutdown() {
        carpets.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        register(event.rebarBlock, event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        register(event.rebarBlock, event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        unregister(event.block)
    }

    private fun register(rebarBlock: io.github.pylonmc.rebar.block.RebarBlock, block: Block) {
        val trapped = when (rebarBlock) {
            is TrappedTraderCarpetBlock -> true
            is TraderCarpetBlock -> false
            else -> return
        }
        register(block, trapped)
    }

    private fun register(block: Block, trapped: Boolean) {
        val point = CarpetPoint(block.world.uid, block.x, block.y, block.z, trapped)
        val key = ChunkKey(point.worldId, point.x shr 4, point.z shr 4)
        val bucket = carpets.computeIfAbsent(key) { ConcurrentHashMap.newKeySet() }
        // 同一位置可能因重载先加载普通地毯再换为陷阱地毯，按坐标去重并更新 trapped 标记。
        bucket.removeIf { it.x == point.x && it.y == point.y && it.z == point.z }
        bucket.add(point)
    }

    private fun unregister(block: Block) {
        val key = ChunkKey(block.world.uid, block.x shr 4, block.z shr 4)
        carpets.computeIfPresent(key) { _, bucket ->
            bucket.removeIf { it.x == block.x && it.y == block.y && it.z == block.z }
            if (bucket.isEmpty()) null else bucket
        }
    }

    // ---- 生成重定向 ----

    @EventHandler(priority = EventPriority.NORMAL)
    fun onCreatureSpawn(event: CreatureSpawnEvent) {
        val entity = event.entity
        if (entity.type != EntityType.WANDERING_TRADER && entity.type != EntityType.TRADER_LLAMA) return
        if (carpets.isEmpty()) return
        val point = nearestCarpet(entity) ?: return

        // 与 Utilitarian `entity.setPos(pos.getBottomCenter())` 一致。
        val destination = Location(entity.world, point.x + 0.5, point.y.toDouble(), point.z + 0.5)
        entity.teleport(destination)

        if (point.trapped && TraderCarpetConfig.settings.killOnTrapped && !entity.isDead) {
            entity.noDamageTicks = 0
            val source = DamageSource.builder(DamageType.GENERIC_KILL)
                .withDamageLocation(destination)
                .build()
            entity.damage(1000.0, source)
        }
    }

    /** 在配置半径内找距离实体最近的地毯；半径外返回 null。 */
    private fun nearestCarpet(entity: LivingEntity): CarpetPoint? {
        val radius = TraderCarpetConfig.settings.radiusBlocks
        val radiusSq = (radius * radius).toLong()
        val world = entity.world
        val worldId = world.uid
        val loc = entity.location
        val bx = loc.blockX
        val by = loc.blockY
        val bz = loc.blockZ
        val chunkX = bx shr 4
        val chunkZ = bz shr 4
        val chunkRadius = ceil(radius / 16.0).toInt()

        var best: CarpetPoint? = null
        var bestDistSq = Long.MAX_VALUE
        for (dx in -chunkRadius..chunkRadius) {
            for (dz in -chunkRadius..chunkRadius) {
                val bucket = carpets[ChunkKey(worldId, chunkX + dx, chunkZ + dz)] ?: continue
                for (point in bucket) {
                    val block = world.getBlockAt(point.x, point.y, point.z)
                    if (!world.isChunkLoaded(point.x shr 4, point.z shr 4)) {
                        unregister(block)
                        continue
                    }
                    val current = BlockStorage.get(block)
                    if (current !is TraderCarpetBlock && current !is TrappedTraderCarpetBlock) {
                        unregister(block)
                        continue
                    }
                    val ddx = (point.x - bx).toLong()
                    val ddy = (point.y - by).toLong()
                    val ddz = (point.z - bz).toLong()
                    val distSq = ddx * ddx + ddy * ddy + ddz * ddz
                    if (distSq > radiusSq || distSq >= bestDistSq) continue
                    best = if (current is TrappedTraderCarpetBlock) point.copy(trapped = true) else point.copy(trapped = false)
                    bestDistSq = distSq
                }
            }
        }
        return best
    }
}

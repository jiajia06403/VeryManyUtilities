package io.github.verymanyutilities.torch

import com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent
import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.CreatureSpawnEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.floor

/**
 * 卓越火炬（Magnum Torch）管理器。
 *
 * 监听已放置/已加载的 [MagnumTorchBlock]，按区块建立空间索引，在 Paper 的
 * `PreCreatureSpawnEvent`（实体构造之前）与 `CreatureSpawnEvent`（兜底）中拦截
 * `SpawnReason.NATURAL` 的自然刷怪；刷怪笼、刷怪蛋、袭击、诅咒之土等其它原因不受影响。
 *
 * 为什么在 Pre 事件拦截：Paper 在实体构造与光照检查之前就触发 PreCreatureSpawnEvent，
 * 直接取消可避免反复构造/丢弃实体带来的 CPU 与 GC 开销；同时按 Paper API 约定保留
 * CreatureSpawnEvent 监听作为兜底。
 *
 * 物理方块为硬度 -1 的屏障，生存模式下无法按正常时长挖掘；[onBlockDamage] 在
 * `BlockDamageEvent`（LOWEST）中仅把卓越火炬标记为瞬间破坏，不绕过 Rebar 的破坏保护
 * 与掉落流程（服务端随后仍走正常的 BlockBreakEvent / RebarBlockBreakEvent）。
 */
internal object MagnumTorchManager : Listener {

    private data class ChunkKey(val worldId: UUID, val cx: Int, val cz: Int)

    private data class BlockKey(val worldId: UUID, val x: Int, val y: Int, val z: Int)

    private data class TorchPoint(
        val worldId: UUID,
        val x: Double,
        val y: Double,
        val z: Double,
        val horizontalRadius: Double,
        val verticalRadius: Double,
        val horizontalRadiusSq: Double,
        val verticalRadiusSq: Double,
        val shape: MagnumTorchConfig.Shape,
        /** 该火炬影响到的所有区块，用于 O(1) 查询与反注册。 */
        val coveredChunks: List<ChunkKey>,
    )

    /** 区块 → 覆盖该区块的火炬。 */
    private val index = ConcurrentHashMap<ChunkKey, CopyOnWriteArrayList<TorchPoint>>()

    /** 方块位置 → 已登记的火炬，避免放置/加载事件重复登记并支持精确反注册。 */
    private val points = ConcurrentHashMap<BlockKey, TorchPoint>()

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        shutdown()
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 补登记：插件重载时世界中可能已经有加载好的卓越火炬，不会再触发加载事件。
        runCatching {
            BlockStorage.getByType(MagnumTorchBlock::class.java).forEach { register(it.block) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的卓越火炬失败: ${error.message}")
        }
    }

    fun shutdown() {
        HandlerList.unregisterAll(this)
        index.clear()
        points.clear()
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is MagnumTorchBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is MagnumTorchBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is MagnumTorchBlock) unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is MagnumTorchBlock) unregister(event.block)
    }

    /**
     * 物理方块是屏障（硬度为 -1）；生存模式下客户端仍会发送挖掘开始包并触发 [BlockDamageEvent]。
     * 这里只把卓越火炬标记为瞬间破坏，不取消 / 伪造破坏事件，服务端随后仍走正常的
     * BlockBreakEvent 与 Rebar 破坏保护、掉落及 [RebarBlockBreakEvent] 流程。
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onBlockDamage(event: BlockDamageEvent) {
        if (BlockStorage.get(event.block) !is MagnumTorchBlock) return
        event.instaBreak = true
    }

    private fun register(block: org.bukkit.block.Block) {
        unregister(block)
        val settings = MagnumTorchConfig.settings
        val x = block.x + 0.5
        val y = block.y + 0.5
        val z = block.z + 0.5
        val hr = settings.horizontalRadius
        val vr = settings.verticalRadius

        val minCx = floor((x - hr) / 16.0).toInt()
        val maxCx = floor((x + hr) / 16.0).toInt()
        val minCz = floor((z - hr) / 16.0).toInt()
        val maxCz = floor((z + hr) / 16.0).toInt()
        val covered = ArrayList<ChunkKey>((maxCx - minCx + 1) * (maxCz - minCz + 1))
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                covered.add(ChunkKey(block.world.uid, cx, cz))
            }
        }

        val point = TorchPoint(
            worldId = block.world.uid,
            x = x, y = y, z = z,
            horizontalRadius = hr,
            verticalRadius = vr,
            horizontalRadiusSq = hr * hr,
            verticalRadiusSq = vr * vr,
            shape = settings.shape,
            coveredChunks = covered,
        )
        val key = BlockKey(block.world.uid, block.x, block.y, block.z)
        points[key] = point
        for (chunk in covered) {
            index.computeIfAbsent(chunk) { CopyOnWriteArrayList() }.add(point)
        }
    }

    private fun unregister(block: org.bukkit.block.Block) {
        val key = BlockKey(block.world.uid, block.x, block.y, block.z)
        val point = points.remove(key) ?: return
        for (chunk in point.coveredChunks) {
            val list = index[chunk] ?: continue
            list.removeIf { it === point }
            if (list.isEmpty()) index.remove(chunk, list)
        }
    }

    // ---- 自然刷怪拦截 ----

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onPreCreatureSpawn(event: PreCreatureSpawnEvent) {
        if (event.reason != CreatureSpawnEvent.SpawnReason.NATURAL) return
        val loc = event.spawnLocation
        if (!isSuppressed(loc.world.uid, loc.x, loc.y, loc.z)) return

        event.isCancelled = true
        event.setShouldAbortSpawn(true)
    }

    /** Paper API 约定：PreCreatureSpawnEvent 仅覆盖部分情况，必须保留 CreatureSpawnEvent 兜底。 */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onCreatureSpawn(event: CreatureSpawnEvent) {
        if (event.spawnReason != CreatureSpawnEvent.SpawnReason.NATURAL) return
        val loc = event.location
        if (!isSuppressed(loc.world.uid, loc.x, loc.y, loc.z)) return

        event.isCancelled = true
    }

    private fun isSuppressed(worldId: UUID, x: Double, y: Double, z: Double): Boolean {
        val chunk = ChunkKey(worldId, floor(x / 16.0).toInt(), floor(z / 16.0).toInt())
        val candidates = index[chunk] ?: return false
        for (point in candidates) {
            if (contains(point, x, y, z)) return true
        }
        return false
    }

    private fun contains(point: TorchPoint, x: Double, y: Double, z: Double): Boolean {
        val dx = x - point.x
        val dy = y - point.y
        val dz = z - point.z
        return when (point.shape) {
            MagnumTorchConfig.Shape.ELLIPSOID ->
                (dx * dx + dz * dz) / point.horizontalRadiusSq + (dy * dy) / point.verticalRadiusSq <= 1.0

            MagnumTorchConfig.Shape.CYLINDER ->
                dx * dx + dz * dz <= point.horizontalRadiusSq && dy * dy <= point.verticalRadiusSq

            MagnumTorchConfig.Shape.CUBOID ->
                dx * dx <= point.horizontalRadiusSq && dy * dy <= point.verticalRadiusSq &&
                    dz * dz <= point.horizontalRadiusSq
        }
    }

}

package io.github.verymanyutilites.cursed

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilites.VeryManyUtilitesAddon
import org.bukkit.Bukkit
import org.bukkit.Difficulty
import org.bukkit.GameRules
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Enemy
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 诅咒之土管理器（复古 ExU）。
 *
 * 维护「已加载的诅咒之土方块」集合，并由一个周期性任务在方块上方尝试生成敌对生物：
 * - 无视光照等级，但只在有玩家在附近、非和平难度、未禁用 `spawn_mobs` 游戏规则且区块已加载时刷怪；
 * - 每周期从集合中随机挑选最多 `max-blocks-per-cycle` 个方块，每个方块最多尝试 `attempts-per-block` 次；
 * - 刷怪点周围 `mob-cap-radius` 内的敌对生物（[Enemy]）数量达到 `mob-cap` 后跳过，避免刷爆与卡服；
 * - 生成时使用 `SPAWNER` 原因，其它保护/统计插件仍可通过 `CreatureSpawnEvent` 监听或取消。
 */
object CursedEarthManager : Listener {

    /** 已加载诅咒之土的坐标（[worldId] 使用世界 UID，避免持有 World 引用导致泄漏）。 */
    private data class CursedBlockPoint(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    private val blocks = ConcurrentHashMap.newKeySet<CursedBlockPoint>()

    private val random = Random.Default

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitesAddon) {
        // 幂等：重复初始化（例如插件重载）时取消旧任务并重新登记监听器。
        task?.cancel()
        task = null
        blocks.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 补登记：插件重载时世界中可能已经有加载好的诅咒之土，不会再触发加载事件。
        runCatching {
            BlockStorage.getByType(CursedEarthBlock::class.java).forEach { register(it.block) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的诅咒之土失败: ${error.message}")
        }

        val interval = CursedEarthConfig.settings.intervalTicks
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick(plugin) }, interval, interval)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        blocks.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is CursedEarthBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is CursedEarthBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is CursedEarthBlock) unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is CursedEarthBlock) unregister(event.block)
    }

    private fun register(block: Block) {
        blocks.add(CursedBlockPoint(block.world.uid, block.x, block.y, block.z))
    }

    private fun unregister(block: Block) {
        blocks.remove(CursedBlockPoint(block.world.uid, block.x, block.y, block.z))
    }

    // ---- 周期刷怪 ----

    private fun tick(plugin: VeryManyUtilitesAddon) {
        if (!plugin.isEnabled) return
        if (blocks.isEmpty()) return
        val settings = CursedEarthConfig.settings
        if (settings.mobs.isEmpty()) return

        val selected = blocks.toList().shuffled(random).take(settings.maxBlocksPerCycle)
        for (point in selected) {
            trySpawnAt(point, settings)
        }
    }

    private fun trySpawnAt(point: CursedBlockPoint, settings: CursedEarthConfig.CursedEarthSettings) {
        val world = Bukkit.getWorld(point.worldId) ?: return
        if (world.difficulty == Difficulty.PEACEFUL) return
        if (!world.getGameRuleValue(GameRules.SPAWN_MOBS)) return
        if (!world.isChunkLoaded(point.x shr 4, point.z shr 4)) return

        // 方块仍在且仍是诅咒之土；否则清理陈旧记录。
        val block = world.getBlockAt(point.x, point.y, point.z)
        if (BlockStorage.get(block) !is CursedEarthBlock) {
            blocks.remove(point)
            return
        }

        // 上方必须是空气/可替换方块，且不能是液体。
        val above = world.getBlockAt(point.x, point.y + 1, point.z)
        if (!above.isReplaceable || above.isLiquid) return

        val spawnLocation = Location(world, point.x + 0.5, point.y + 1.0, point.z + 0.5)

        // 附近没有玩家时不刷怪（避免无意义地加载/消耗实体）。
        if (world.getNearbyPlayers(spawnLocation, settings.activationRadius).isEmpty()) return

        repeat(settings.attemptsPerBlock) {
            val enemyCount = world.getNearbyLivingEntities(spawnLocation, settings.mobCapRadius) { it is Enemy }.size
            if (enemyCount >= settings.mobCap) return
            val type = settings.mobs[random.nextInt(settings.mobs.size)]
            spawnMob(world, spawnLocation, type)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun spawnMob(world: World, location: Location, type: EntityType) {
        val clazz = type.entityClass?.asSubclass(LivingEntity::class.java) ?: return
        // Paper 的 5 参数 spawn：显式指定 randomizeData = true 与 SPAWNER 原因。
        // 生成失败（被其它插件取消、区域限制、位置非法等）时静默跳过。
        runCatching {
            world.spawn(
                location,
                clazz as Class<LivingEntity>,
                CreatureSpawnEvent.SpawnReason.SPAWNER,
                true,
                null,
            )
        }
    }
}

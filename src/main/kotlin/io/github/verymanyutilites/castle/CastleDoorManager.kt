package io.github.verymanyutilites.castle

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilites.VeryManyUtilitesAddon
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 城堡门调度管理器：逐 tick 推进状态机，行为与暮色森林 `CastleDoorBlock` 一致。
 *
 * 时间参数：
 * - 触发后等待 `2 + rand(5)` tick（2..6 tick）才真正消失；
 * - 消失持续 80 tick（4 秒）；
 * - 之后先进入短暂激活态 `2 + rand(5)` tick，再真正重新出现（与暮色相同，期间会响两次出现音效）。
 *
 * 消失中的门会把物理方块临时设为空气，块数据仍留在 Rebar 的 [BlockStorage] 中；
 * 状态与绝对切换时刻（`world.fullTime`）持久化在方块 PDC 里，区块卸载 / 重启后继续恢复。
 */
object CastleDoorManager : Listener {

    private const val VANISH_TICKS = 80L

    /** 与暮色一致：`2 + random.nextInt(5)`，即 2..6 tick。 */
    private const val ACTIVATION_DELAY_BASE = 2
    private const val ACTIVATION_DELAY_RANDOM_BOUND = 5

    /** 只检查六个正交方向，对应暮色 `Direction.values()`。 */
    private val FACES = listOf(
        BlockFace.NORTH,
        BlockFace.SOUTH,
        BlockFace.EAST,
        BlockFace.WEST,
        BlockFace.UP,
        BlockFace.DOWN,
    )

    /** 当前已加载的城堡门方块。 */
    private val doors = ConcurrentHashMap.newKeySet<CastleDoorBlock>()

    private val random = Random.Default

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        task = null
        doors.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 兼容 /reload 或热启用：把已加载的门纳入管理，并按当前红石状态初始化，避免误触发。
        runCatching {
            BlockStorage.getByType(CastleDoorBlock::class.java)
                .filterIsInstance<CastleDoorBlock>()
                .forEach { door -> register(door, checkRedstoneNow = true) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的城堡门失败: ${error.message}")
        }

        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick() }, 1L, 1L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        doors.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        val door = event.rebarBlock as? CastleDoorBlock ?: return
        register(door, checkRedstoneNow = false)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        val door = event.rebarBlock as? CastleDoorBlock ?: return
        register(door, checkRedstoneNow = true)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        val door = event.rebarBlock as? CastleDoorBlock ?: return
        doors.remove(door)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        val door = event.rebarBlock as? CastleDoorBlock ?: return
        doors.remove(door)
    }

    private fun register(door: CastleDoorBlock, checkRedstoneNow: Boolean) {
        normalizePhysicalState(door)
        // 已加载的常通电门不应在重载/重进时自动再次触发；新放置的门则允许被已有红石信号触发。
        door.wasPowered = if (checkRedstoneNow) door.block.isBlockPowered else false
        doors.add(door)
    }

    /** 校正物理方块：消失中必须是空气，否则必须是该样式对应的方块材质。 */
    private fun normalizePhysicalState(door: CastleDoorBlock) {
        if (!door.isChunkLoaded) return
        val block = door.block
        val expected = if (door.vanished) Material.AIR else door.schema.material
        if (block.type != expected) {
            block.setType(expected, false)
        }
    }

    // ---- 触发 ----

    /** 对应暮色森林 `onActivation`：消失中或已激活时返回 false，否则进入激活态并安排切换。 */
    internal fun tryActivate(door: CastleDoorBlock): Boolean {
        if (door.vanished || door.active) return false
        door.active = true
        door.transitionAt = door.block.world.fullTime + activationDelay()
        return true
    }

    private fun activationDelay(): Long =
        (ACTIVATION_DELAY_BASE + random.nextInt(ACTIVATION_DELAY_RANDOM_BOUND)).toLong()

    // ---- 每 tick 调度 ----

    private fun tick() {
        if (doors.isEmpty()) return
        for (door in doors.toList()) {
            try {
                if (!door.isChunkLoaded) {
                    doors.remove(door)
                    continue
                }
                val block = door.block

                // 红石：只在信号上升沿触发（对应暮色 neighborChanged 中的 hasNeighborSignal）。
                val powered = block.isBlockPowered
                if (powered && !door.wasPowered) {
                    tryActivate(door)
                }
                door.wasPowered = powered

                val deadline = door.transitionAt
                if (deadline >= 0L && block.world.fullTime >= deadline) {
                    processTransition(door)
                }
            } catch (error: Exception) {
                doors.remove(door)
                VeryManyUtilitesAddon.instance.logger.warning(
                    "处理城堡门时出错（${door.block.location}）: ${error.message}"
                )
            }
        }
    }

    /** 对应暮色森林 `CastleDoorBlock.tick` 的两阶段状态机。 */
    private fun processTransition(door: CastleDoorBlock) {
        door.transitionAt = -1L
        val block = door.block
        val world = block.world

        if (door.vanished) {
            if (door.active) {
                // 第二阶段：真正重新出现。
                door.vanished = false
                door.active = false
                block.setType(door.schema.material, false)
                playReappearSound(block)
            } else {
                // 80 tick 结束：先进入短暂激活态，2..6 tick 后才真正出现（暮色原逻辑）。
                door.active = true
                door.transitionAt = world.fullTime + activationDelay()
                playReappearSound(block)
            }
            return
        }

        if (!door.active) return

        // 激活结束：消失，并安排 80 tick 后恢复。
        door.vanished = true
        door.active = false
        block.setType(Material.AIR, false)
        door.transitionAt = world.fullTime + VANISH_TICKS
        playVanishSound(block)
        spawnVanishParticles(block)

        // 触发相邻的同种城堡门（六个正交方向，连锁传播由每个门消失时继续扩散）。
        for (face in FACES) {
            val neighborBlock = block.getRelative(face)
            if (!neighborBlock.isChunkLoaded) continue
            val neighbor = BlockStorage.get(neighborBlock) as? CastleDoorBlock ?: continue
            if (neighbor.key != door.key) continue
            tryActivate(neighbor)
        }
    }

    // ---- 声音与粒子（与暮色一致：消失/出现均使用 block.fire.extinguish）----

    private fun playVanishSound(block: Block) {
        block.world.playSound(
            block.location.toCenterLocation(),
            Sound.BLOCK_FIRE_EXTINGUISH,
            SoundCategory.BLOCKS,
            0.125f,
            random.nextFloat() * 0.25f + 1.75f,
        )
    }

    private fun playReappearSound(block: Block) {
        block.world.playSound(
            block.location.toCenterLocation(),
            Sound.BLOCK_FIRE_EXTINGUISH,
            SoundCategory.BLOCKS,
            0.125f,
            random.nextFloat() * 0.25f + 1.25f,
        )
    }

    private fun spawnVanishParticles(block: Block) {
        val world = block.world
        val center = block.location.toCenterLocation()
        // 暮色为 4×4×4 的黑色湮灭粒子；原版用黑色墨汁粒子近似覆盖整个方块空间。
        world.spawnParticle(Particle.SQUID_INK, center, 64, 0.5, 0.5, 0.5, 0.0)
    }
}

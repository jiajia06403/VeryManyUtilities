package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Material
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
 * 状态机完全对应暮色的两个布尔属性（`ACTIVE` / `VANISHED`）：
 *
 * | 阶段 | ACTIVE | VANISHED | 暮色对应 |
 * |------|--------|----------|----------|
 * | 静止 | false  | false    | 初始状态 |
 * | 已激活 | true | false    | `changeToActiveBlock` 后等待 `2 + rand(5)` tick |
 * | 已消失 | false | true     | 消失后等待 80 tick |
 * | 消失待恢复 | true | true  | 80 tick 后再次 `changeToActiveBlock`，等待 `2 + rand(5)` tick |
 *
 * 时间与音效均按暮色原始设定：
 * - 触发后等待 `2 + rand(5)` tick（2..6 tick）才真正消失；
 * - 消失持续 80 tick（4 秒）；
 * - 之后先进入短暂激活态 `2 + rand(5)` tick，再真正重新出现（两次出现音效与暮色一致）；
 * - 相邻门连锁激活每级同样等待 `2 + rand(5)` tick，且不区分填充材质（暮色所有城堡门一起消失）。
 *
 * 红石触发语义同样对齐暮色：暮色用 `neighborChanged`（只在邻居变化时检查），
 * 因此门自身状态变化不会造成重复触发；本实现改为分频轮询，
 * 通过「仅在完全静止时检测上升沿」+「恢复瞬间重置边沿判定」来复现同样的行为：
 * - 状态切换（存在待处理 `transitionAt >= 0` 的门）仍逐 tick 推进，切换时机与原实现一致；
 * - 静止门的红石检测降频为每 [POWER_CHECK_INTERVAL_TICKS]（5）tick 一次，以降低逐 tick 遍历与充能查询开销。
 *   权衡：红石信号变化到触发最多可能滞后约 4 tick（一个轮询间隔减 1），
 *   短于轮询间隔的瞬时脉冲也可能被漏检。
 *
 * 门开关时不生成粒子；消失期间由 [CastleDoorBlock] 在原位显示一个
 * 0.125 倍大小的黄绿色染色玻璃展示实体。外观（资源包 overlay 贴图属性）由
 * [CastleDoorBlock.getBlockTextureProperties] 决定：静止时叠加红色同心方块图案、
 * 激活期间变为黄绿色、完全消失时不渲染；每次状态切换都会调用
 * [CastleDoorBlock.refreshBlockTextureItem] 刷新展示实体。消失中的门会把物理方块临时设为结构空位，
 * 块数据仍留在 Rebar 的 [BlockStorage] 中；状态与绝对切换时刻（`world.gameTime`，
 * 即世界总游戏刻，不受 `doDaylightCycle` / 时钟暂停影响）
 * 持久化在方块 PDC 里，区块卸载 / 重启后继续恢复。
 */
object CastleDoorManager : Listener {

    private const val VANISH_TICKS = 80L

    /**
     * 静止门红石检测的轮询间隔（tick）。
     * 状态切换仍逐 tick 推进；红石检测每 5 tick 一次，最坏情况下会带来约 4 tick 的触发延迟。
     */
    private const val POWER_CHECK_INTERVAL_TICKS = 5L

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

    /** 有待处理状态切换（`transitionAt >= 0`）的门，由 `tick()` 逐 tick 推进。 */
    private val pendingTransitions = ConcurrentHashMap.newKeySet<CastleDoorBlock>()

    private val random = Random.Default

    private var task: BukkitTask? = null

    /** 自启动以来的 tick 计数，用于给静止门的红石轮询分频。 */
    private var tickCounter: Long = 0L

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        task?.cancel()
        task = null
        doors.clear()
        pendingTransitions.clear()
        tickCounter = 0L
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
        pendingTransitions.clear()
        tickCounter = 0L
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
        pendingTransitions.remove(door)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        val door = event.rebarBlock as? CastleDoorBlock ?: return
        doors.remove(door)
        pendingTransitions.remove(door)
    }

    private fun register(door: CastleDoorBlock, checkRedstoneNow: Boolean) {
        normalizePhysicalState(door)
        // 让资源包外观（overlay 贴图属性）与当前状态保持一致：区块加载 / 重启恢复 / 热启用后，
        // 展示实体的物品组件可能与 PDC 恢复出的状态不同步，这里补一次刷新。
        door.refreshBlockTextureItem()
        if (door.vanished) {
            door.showVanishedMarker()
        } else {
            door.hideVanishedMarker()
        }
        // 已加载的常通电门不应在重载/重进时自动再次触发；新放置的门则允许被已有红石信号触发。
        door.wasPowered = if (checkRedstoneNow) isPowered(door.block) else false
        doors.add(door)
        // 区块加载 / 重启恢复 / 热启用时可能带着未完成的切换时刻重新登记，需重新纳入逐 tick 调度。
        if (door.transitionAt >= 0L) {
            pendingTransitions.add(door)
        }
    }

    /** 强充能与弱充能都视为有红石信号（含红石粉、拉杆所在方块等弱充能场景）。 */
    private fun isPowered(block: Block): Boolean =
        block.isBlockPowered || block.isBlockIndirectlyPowered

    /** 校正物理方块：消失中必须是结构空位，否则必须是当前填充（或空框架）的方块状态（含放置朝向）。 */
    private fun normalizePhysicalState(door: CastleDoorBlock) {
        if (!door.isChunkLoaded) return
        val block = door.block
        if (door.vanished) {
            if (block.type != Material.STRUCTURE_VOID) {
                block.setType(Material.STRUCTURE_VOID, false)
            }
        } else {
            val data = door.visibleBlockData()
            if (block.blockData != data) {
                block.setBlockData(data, false)
            }
        }
    }

    // ---- 触发 ----

    /** 对应暮色森林 `onActivation`：消失中或已激活时返回 false，否则进入激活态并安排切换。 */
    internal fun tryActivate(door: CastleDoorBlock): Boolean {
        if (door.vanished || door.active) return false
        door.active = true
        // 外观切换为黄绿色同心方块图案（overlay=lime）。
        door.refreshBlockTextureItem()
        scheduleTransition(door, door.block.world.gameTime + activationDelay())
        return true
    }

    /** 为门安排下一次状态切换时刻，并确保其进入逐 tick 待切换集合。 */
    private fun scheduleTransition(door: CastleDoorBlock, deadline: Long) {
        door.transitionAt = deadline
        pendingTransitions.add(door)
    }

    private fun activationDelay(): Long =
        (ACTIVATION_DELAY_BASE + random.nextInt(ACTIVATION_DELAY_RANDOM_BOUND)).toLong()

    // ---- 每 tick 调度 ----

    private fun tick() {
        if (doors.isEmpty() && pendingTransitions.isEmpty()) return
        tickCounter++

        // 状态切换仍逐 tick 推进，只遍历待切换的门。
        advanceTransitions()

        // 静止门的红石检测降频为每 POWER_CHECK_INTERVAL_TICKS tick 一次。
        if (tickCounter % POWER_CHECK_INTERVAL_TICKS == 0L) {
            pollRedstone()
        }
    }

    /** 推进所有 `transitionAt >= 0` 的门的状态切换。 */
    private fun advanceTransitions() {
        if (pendingTransitions.isEmpty()) return
        for (door in pendingTransitions) {
            try {
                if (!door.isChunkLoaded) {
                    // 区块已卸载：从两个集合移除，等待 onBlockLoad 重新登记。
                    pendingTransitions.remove(door)
                    doors.remove(door)
                    continue
                }
                if (door.transitionAt < 0L) {
                    // 无待处理切换（例如恢复出现分支已清空）：只需移出待切换集合。
                    pendingTransitions.remove(door)
                    continue
                }
                val block = door.block
                if (block.world.gameTime >= door.transitionAt) {
                    processTransition(door)
                }
            } catch (error: Exception) {
                doors.remove(door)
                pendingTransitions.remove(door)
                VeryManyUtilitiesAddon.instance.logger.warning(
                    "处理城堡门时出错（${door.block.location}）: ${error.message}"
                )
            }
        }
    }

    /** 按 [POWER_CHECK_INTERVAL_TICKS] 轮询静止门的红石上升沿。 */
    private fun pollRedstone() {
        for (door in doors) {
            try {
                if (!door.isChunkLoaded) {
                    doors.remove(door)
                    pendingTransitions.remove(door)
                    continue
                }

                // 红石：只在信号上升沿触发（对应暮色 neighborChanged 中的 hasNeighborSignal）。
                // 同时接受强充能与弱充能。
                //
                // 暮色森林只在「邻居变化」时检查红石（neighborChanged），门自身状态变化不会再次触发。
                // 这里改成分频轮询，必须额外排除激活 / 消失阶段，否则门恢复成可充能方块的那一 tick
                // 会被误判为上升沿，导致门刚恢复就再次消失（与暮色原始行为不符）。
                if (!door.vanished && !door.active) {
                    val block = door.block
                    val powered = isPowered(block)
                    if (powered && !door.wasPowered) {
                        tryActivate(door)
                    }
                    door.wasPowered = powered
                }
            } catch (error: Exception) {
                doors.remove(door)
                pendingTransitions.remove(door)
                VeryManyUtilitiesAddon.instance.logger.warning(
                    "处理城堡门时出错（${door.block.location}）: ${error.message}"
                )
            }
        }
    }

    /** 对应暮色森林 `CastleDoorBlock.tick` 的两阶段状态机。 */
    private fun processTransition(door: CastleDoorBlock) {
        door.transitionAt = -1L
        pendingTransitions.remove(door)
        val block = door.block
        val world = block.world

        if (door.vanished) {
            if (door.active) {
                // 第二阶段：真正重新出现（暮色：VANISHED=false, ACTIVE=false）。
                door.vanished = false
                door.active = false
                door.hideVanishedMarker()
                block.setBlockData(door.visibleBlockData(), false)
                // 恢复瞬间必须把红石边沿判定重置为「已通电」：
                // 门恢复成可被红石充能的方块后，若红石仍接着电，下一 tick 会被当成上升沿，
                // 门刚恢复就再次消失。暮色森林不存在该问题，因为它的门在消失期间依然是原方块，
                // 不会因为自身状态变化产生新的红石边沿。
                door.wasPowered = true
                // 重新出现：外观回到红色同心方块图案（overlay=red）。
                door.refreshBlockTextureItem()
                // 最终恢复出现分支：transitionAt 保持 -1，不再重新加入 pendingTransitions。
            } else {
                // 80 tick 结束：先进入短暂激活态，2..6 tick 后才真正出现（暮色原逻辑）。
                door.active = true
                // 短暂激活期间外观为黄绿色（overlay=lime）。
                door.refreshBlockTextureItem()
                scheduleTransition(door, world.gameTime + activationDelay())
            }
            playReappearSound(block)
            return
        }

        if (!door.active) return

        // 激活结束：消失，并安排 80 tick 后恢复。
        door.vanished = true
        door.active = false
        // 消失期间外观不渲染图案（overlay=none）。
        door.refreshBlockTextureItem()
        block.setType(Material.STRUCTURE_VOID, false)
        door.showVanishedMarker()
        scheduleTransition(door, world.gameTime + VANISH_TICKS)
        playVanishSound(block)

        // 触发相邻的城堡门（暮色森林 `checkAndActivateCastleDoor`：所有相邻城堡门都会一起消失，
        // 不区分填充材质；已在激活 / 消失中的门会被 tryActivate 忽略，对应暮色的 !VANISHED && !ACTIVE 判断）。
        for (face in FACES) {
            val neighborBlock = block.getRelative(face)
            if (!neighborBlock.isChunkLoaded) continue
            val neighbor = BlockStorage.get(neighborBlock) as? CastleDoorBlock ?: continue
            tryActivate(neighbor)
        }
    }

    // ---- 音效（按暮色原始音量 / 音高设置：消失 / 出现均播放）----
    //
    // 暮色森林原版引用的是 block.fire.extinguish（实际音频 random/fizz），听感偏嘶声；
    // 这里改用气泡感更接近原版听感的原版酿造台冒泡声（block.brewing_stand.brew），
    // 音量与音高范围仍严格保持暮色数值（消失 0.125 / 1.75~2.0，出现 0.125 / 1.25~1.5）。

    private fun playVanishSound(block: Block) {
        block.world.playSound(
            block.location.toCenterLocation(),
            Sound.BLOCK_BREWING_STAND_BREW,
            SoundCategory.BLOCKS,
            0.125f,
            random.nextFloat() * 0.25f + 1.75f,
        )
    }

    private fun playReappearSound(block: Block) {
        block.world.playSound(
            block.location.toCenterLocation(),
            Sound.BLOCK_BREWING_STAND_BREW,
            SoundCategory.BLOCKS,
            0.125f,
            random.nextFloat() * 0.25f + 1.25f,
        )
    }
}

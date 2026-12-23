package io.github.verymanyutilites.sound

import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuConfig
import io.github.verymanyutilites.VmuKeys
import io.github.verymanyutilites.block.RainMufflerBlock
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.WeatherType
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.persistence.PersistentDataType
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 雨声消音器管理器（仿若无雨）。
 *
 * 客户端雨声与雨粒子由本地天气状态驱动，服务端无法通过声音数据包消除；
 * 因此这里对范围内（或开启个人静雨模式）的玩家使用 Paper 的单人天气
 * `setPlayerWeather(CLEAR)`，让客户端按晴天渲染；离开范围 / 雨停 / 方块被拆时
 * 用 `resetPlayerWeather()` 恢复世界真实天气。只影响该玩家的视觉与雨声，不改变世界天气。
 *
 * 个人静雨模式存在玩家 PDC 中，跨死亡、跨世界、重新登录依旧生效。
 */
object RainMufflerManager : Listener {

    /** 检查间隔（tick）。天气变化与玩家移动最多延迟这么久生效。 */
    private const val CHECK_INTERVAL_TICKS = 10L

    private data class MufflerPoint(
        val worldId: UUID,
        val x: Double,
        val y: Double,
        val z: Double,
        val radiusSq: Double,
    )

    private val mufflers = ConcurrentHashMap<UUID, CopyOnWriteArrayList<MufflerPoint>>()

    /** 当前被我们设置为晴天、需要负责恢复的玩家。 */
    private val fakedClear = ConcurrentHashMap.newKeySet<UUID>()

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitesAddon) {
        plugin.server.pluginManager.registerEvents(this, plugin)
        plugin.server.onlinePlayers.forEach { refresh(it) }
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable {
            plugin.server.onlinePlayers.forEach { refresh(it) }
        }, CHECK_INTERVAL_TICKS, CHECK_INTERVAL_TICKS)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        val plugin = VeryManyUtilitesAddon.instance
        plugin.server.onlinePlayers.forEach { player ->
            if (fakedClear.remove(player.uniqueId)) {
                runCatching { player.resetPlayerWeather() }
            }
        }
        fakedClear.clear()
        mufflers.clear()
    }

    // ---- 消音器登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is RainMufflerBlock) {
            register(event.block)
            refreshAll()
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is RainMufflerBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is RainMufflerBlock) {
            unregister(event.block)
            refreshAll()
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is RainMufflerBlock) unregister(event.block)
    }

    private fun register(block: Block) {
        val radius = VmuConfig.rainMuffler.radius
        val point = MufflerPoint(
            worldId = block.world.uid,
            x = block.x + 0.5,
            y = block.y + 0.5,
            z = block.z + 0.5,
            radiusSq = radius * radius,
        )
        val list = mufflers.computeIfAbsent(point.worldId) { CopyOnWriteArrayList() }
        list.removeIf { samePosition(it, point) }
        list.add(point)
    }

    private fun unregister(block: Block) {
        val worldId = block.world.uid
        val x = block.x + 0.5
        val y = block.y + 0.5
        val z = block.z + 0.5
        mufflers[worldId]?.removeIf { it.x == x && it.y == y && it.z == z }
    }

    private fun samePosition(a: MufflerPoint, b: MufflerPoint): Boolean =
        a.worldId == b.worldId && a.x == b.x && a.y == b.y && a.z == b.z

    // ---- 玩家刷新 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        VeryManyUtilitesAddon.instance.server.scheduler.runTask(
            VeryManyUtilitesAddon.instance,
            Runnable { if (event.player.isOnline) refresh(event.player) },
        )
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        fakedClear.remove(event.player.uniqueId)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onChangedWorld(event: PlayerChangedWorldEvent) {
        VeryManyUtilitesAddon.instance.server.scheduler.runTask(
            VeryManyUtilitesAddon.instance,
            Runnable { if (event.player.isOnline) refresh(event.player) },
        )
    }

    private fun refreshAll() {
        val plugin = VeryManyUtilitesAddon.instance
        if (!plugin.isEnabled) return
        plugin.server.onlinePlayers.forEach { refresh(it) }
    }

    /** 根据世界天气、是否在消音器范围内、个人静雨开关，同步该玩家的客户端天气。 */
    fun refresh(player: Player) {
        if (!player.isOnline) {
            fakedClear.remove(player.uniqueId)
            return
        }
        val desired = player.world.hasStorm() && (isPersonalMuted(player) || isCovered(player))
        if (desired) {
            if (fakedClear.add(player.uniqueId)) {
                runCatching { player.setPlayerWeather(WeatherType.CLEAR) }
                    .onFailure { fakedClear.remove(player.uniqueId) }
            }
        } else if (fakedClear.remove(player.uniqueId)) {
            runCatching { player.resetPlayerWeather() }
        }
    }

    private fun isPersonalMuted(player: Player): Boolean =
        player.persistentDataContainer.get(VmuKeys.RAIN_MUTED, PersistentDataType.BOOLEAN) ?: false

    private fun isCovered(player: Player): Boolean {
        val list = mufflers[player.world.uid] ?: return false
        if (list.isEmpty()) return false
        val loc = player.location
        for (point in list) {
            val dx = loc.x - point.x
            val dy = loc.y - point.y
            val dz = loc.z - point.z
            if (dx * dx + dy * dy + dz * dz <= point.radiusSq) return true
        }
        return false
    }

    /** 空手右键雨声消音器：切换个人静雨模式，并立即刷新天气。 */
    fun togglePersonal(player: Player) {
        val pdc = player.persistentDataContainer
        val current = pdc.get(VmuKeys.RAIN_MUTED, PersistentDataType.BOOLEAN) ?: false
        val next = !current
        pdc.set(VmuKeys.RAIN_MUTED, PersistentDataType.BOOLEAN, next)

        val messageKey = if (next) "personal_on" else "personal_off"
        player.sendActionBar(Component.translatable("verymanyutilites.message.rain_muffler.$messageKey"))
        player.playSound(player, Sound.UI_BUTTON_CLICK, 0.5f, if (next) 1.4f else 0.8f)
        refresh(player)
    }
}

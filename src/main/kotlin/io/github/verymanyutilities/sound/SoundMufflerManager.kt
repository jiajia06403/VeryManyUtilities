package io.github.verymanyutilities.sound

import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuConfig
import io.github.verymanyutilities.block.SoundMufflerBlock
import io.netty.channel.Channel
import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import org.bukkit.Bukkit
import org.bukkit.Particle
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 消音器管理器：维护已放置的消音器位置，并为每个在线玩家的 Netty 连接注入出站拦截器。
 *
 * 拦截 `ClientboundSoundPacket`（固定坐标声音）、`ClientboundSoundEntityPacket`（实体声音）
 * 与 `ClientboundLevelEventPacket`（客户端本地播放的方块/环境音效，如发射器），
 * 把音量按 [VmuConfig.SoundMufflerSettings.reduction] 衰减。
 *
 * 衰减规则以 ExU2 源码 `BlockSoundMuffler#supressSound` 为基准：
 * 声音坐标 `grow(8, 8, 8)` 的立方体（±8 → 17×17×17）内只要有消音器，音量就乘以 `0.05`；
 * 默认 `shape: cube`、`radius: 8` 沿用 ExU2 源码（MC 百科写的 13×13×13 与源码不符，以源码为准）。
 * 但源码的 ×0.05 实测单个消音器仍可听见，因此默认 `reduction: 0.99`（×0.01）：
 * 衰减后低于 [MUTE_THRESHOLD] 直接整包丢弃，单个消音器即可让常规声音完全静音。
 * ExU2 源码在范围内统一衰减、不随距离变化、多个消音器也不叠加；本插件保留 MC 百科描述的
 * 「可叠加」特性（每个覆盖的消音器各乘一次 `1 - reduction`，2 个即 ×0.0001），
 * 并提供 `falloff: linear` 复现百科描述的「距离越近效果越明显」（默认 `none` 保持源码行为）。
 * ExU2 采用客户端 `PlaySoundEvent` 并跳过 `ITickableSound`，服务端拦截无法区分该类本地循环音。
 *
 * 客户端把单条声音的增益限制在 0~1（数据包里的 `volume > 1` 只扩大可听范围，不会更响），
 * 所以衰减时先取有效响度 `min(volume, 1)` 再乘系数，保证「单个消音器 = 听感 ×0.01」；
 * 衰减后低于 [MUTE_THRESHOLD]（0.02）的声音整包丢弃，即完全消音。
 *
 * 音乐 / 唱片（`music_disc.*`）/ 界面 / 语音 / 天气 / 总音量不受影响；
 * 音符盒等同样属于 `records` 分类但不是唱片的声音仍会被消音。
 * `master` 只是普通音效分类（`/playsound ... master` 走这一类），照常消音。
 *
 * 位置缓存在并发容器里，Netty 线程只读缓存，不直接访问 Bukkit 世界 API；
 * 烟雾粒子通过主线程任务生成。每个玩家收到的是按自身音量新建的数据包，
 * 不会因为多个玩家共享同一个数据包而让音量被重复衰减。
 *
 * 说明：玩家自己的脚步声由客户端本地播放，不经过服务端声音数据包，无法在服务端拦截。
 */
object SoundMufflerManager : Listener {

    private const val HANDLER_NAME = "verymanyutilities_sound_muffler"
    private const val SOUND_PACKET = "net.minecraft.network.protocol.game.ClientboundSoundPacket"
    private const val SOUND_ENTITY_PACKET = "net.minecraft.network.protocol.game.ClientboundSoundEntityPacket"
    private const val LEVEL_EVENT_PACKET = "net.minecraft.network.protocol.game.ClientboundLevelEventPacket"

    /** 客户端本地播放的纯音效事件 id 区间（`LevelEvent`，含发射器/门/铁砧等）；粒子类事件不在其中。 */
    private const val SOUND_LEVEL_EVENT_MIN = 1000
    private const val SOUND_LEVEL_EVENT_MAX = 1054
    private const val SOUND_LEVEL_EVENT_ALT_MIN = 1500
    private const val SOUND_LEVEL_EVENT_ALT_MAX = 1504

    /** 唱片机事件：与音乐/唱片一样不受消音器影响。 */
    private const val LEVEL_EVENT_JUKEBOX_PLAY = 1010
    private const val LEVEL_EVENT_JUKEBOX_STOP = 1011

    /** 衰减后音量低于该值的极轻声音（如远处脚步）直接丢弃，避免 90% 衰减后仍可听见。 */
    const val MUTE_THRESHOLD = 0.02f

    /** 完全不受消音器影响的声音类别（小写，取自 `SoundSource.toString()`）。 */
    private val IGNORED_SOURCES = setOf("music", "voice", "ui", "weather")

    /** `records` 分类同时包含唱片与音符盒，只忽略其中的唱片。 */
    private const val RECORDS_SOURCE = "records"
    private const val MUSIC_DISC_PREFIX = "music_disc."

    /** 同一消音器两次烟雾粒子之间的最小间隔。 */
    private const val SMOKE_COOLDOWN_MS = 300L

    private data class MufflerPoint(
        val worldId: UUID,
        val x: Double,
        val y: Double,
        val z: Double,
        val radius: Double,
        val reduction: Double,
        val shape: VmuConfig.SoundMufflerShape,
        val falloff: VmuConfig.SoundMufflerFalloff,
    )

    private val mufflers = ConcurrentHashMap<UUID, CopyOnWriteArrayList<MufflerPoint>>()
    private val playerWorlds = ConcurrentHashMap<UUID, UUID>()
    private val smokeCooldowns = ConcurrentHashMap<MufflerPoint, Long>()

    /** 反射构造替换数据包失败只告警一次，避免每个被消音的声音都刷屏。 */
    private val cloneFailureLogged = AtomicBoolean(false)

    /** 拦截声音数据包过程中出现未预期异常时只告警一次。 */
    private val interceptFailureLogged = AtomicBoolean(false)

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        // 兼容 /reload 或热启用：给已经在线的玩家补注入。
        plugin.server.onlinePlayers.forEach { player ->
            playerWorlds[player.uniqueId] = player.world.uid
            plugin.server.scheduler.runTask(plugin, Runnable { inject(player) })
        }
    }

    fun shutdown() {
        val plugin = VeryManyUtilitiesAddon.instance
        plugin.server.onlinePlayers.forEach { uninjectSafely(it) }
        playerWorlds.clear()
        mufflers.clear()
        smokeCooldowns.clear()
        HandlerList.unregisterAll(this)
    }

    private fun uninjectSafely(player: Player) {
        runCatching { uninject(player) }
    }

    // ---- 消音器登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is SoundMufflerBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is SoundMufflerBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is SoundMufflerBlock) unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is SoundMufflerBlock) unregister(event.block)
    }

    private fun register(block: Block) {
        val settings = VmuConfig.soundMuffler
        val point = MufflerPoint(
            worldId = block.world.uid,
            x = block.x + 0.5,
            y = block.y + 0.5,
            z = block.z + 0.5,
            radius = settings.radius,
            reduction = settings.reduction,
            shape = settings.shape,
            falloff = settings.falloff,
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
        smokeCooldowns.keys.removeIf { it.worldId == worldId && it.x == x && it.y == y && it.z == z }
    }

    private fun samePosition(a: MufflerPoint, b: MufflerPoint): Boolean =
        a.worldId == b.worldId && a.x == b.x && a.y == b.y && a.z == b.z

    // ---- 玩家连接注入 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        playerWorlds[player.uniqueId] = player.world.uid
        VeryManyUtilitiesAddon.instance.server.scheduler.runTask(VeryManyUtilitiesAddon.instance, Runnable {
            if (player.isOnline) inject(player)
        })
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        playerWorlds.remove(event.player.uniqueId)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onChangedWorld(event: PlayerChangedWorldEvent) {
        playerWorlds[event.player.uniqueId] = event.player.world.uid
    }

    private fun inject(player: Player) {
        runCatching {
            val serverPlayer = Reflect.playerHandle(player) ?: return
            val gameListener = Reflect.field(serverPlayer.javaClass, "connection")?.get(serverPlayer) ?: return
            val connection = Reflect.field(gameListener.javaClass, "connection")?.get(gameListener) ?: return
            val channel = Reflect.field(connection.javaClass, "channel")?.get(connection) as? Channel ?: return

            val pipeline = channel.pipeline()
            if (pipeline.get(HANDLER_NAME) != null) return

            val handler = SoundMufflerChannelHandler(player.uniqueId, serverPlayer)
            if (pipeline.get("packet_handler") != null) {
                pipeline.addBefore("packet_handler", HANDLER_NAME, handler)
            } else {
                pipeline.addFirst(HANDLER_NAME, handler)
            }
        }.onFailure { error ->
            VeryManyUtilitiesAddon.instance.logger.warning(
                "为玩家 ${player.name} 注入消音器声音拦截失败: ${error.message}"
            )
        }
    }

    private fun uninject(player: Player) {
        val serverPlayer = Reflect.playerHandle(player) ?: return
        val gameListener = Reflect.field(serverPlayer.javaClass, "connection")?.get(serverPlayer) ?: return
        val connection = Reflect.field(gameListener.javaClass, "connection")?.get(gameListener) ?: return
        val channel = Reflect.field(connection.javaClass, "channel")?.get(connection) as? Channel ?: return
        val pipeline = channel.pipeline()
        if (pipeline.get(HANDLER_NAME) != null) pipeline.remove(HANDLER_NAME)
    }

    // ---- 出站声音数据包拦截 ----

    private sealed class Outcome {
        /** 不修改，按原包发送。 */
        data object Pass : Outcome()

        /** 完全丢弃数据包。 */
        data object Drop : Outcome()

        /** 用新建的数据包替换原包发送。 */
        class Replace(val packet: Any) : Outcome()
    }

    private class SoundMufflerChannelHandler(
        private val playerId: UUID,
        private val serverPlayer: Any,
    ) : ChannelDuplexHandler() {

        override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
            val outcome = try {
                intercept(msg)
            } catch (error: Throwable) {
                if (interceptFailureLogged.compareAndSet(false, true)) {
                    VeryManyUtilitiesAddon.instance.logger.warning(
                        "消音器拦截声音数据包时出错（${msg.javaClass.name}: ${error.message ?: error.javaClass.simpleName}），已原样放行；请检查服务端版本与 Mojang 映射是否兼容"
                    )
                }
                Outcome.Pass
            }
            when (outcome) {
                is Outcome.Drop -> {
                    // 丢弃数据包时仍需完成 promise，避免调用方挂起。
                    promise.setSuccess()
                }
                is Outcome.Replace -> super.write(ctx, outcome.packet, promise)
                is Outcome.Pass -> super.write(ctx, msg, promise)
            }
        }

        private fun intercept(msg: Any): Outcome {
            val className = msg.javaClass.name
            if (className == LEVEL_EVENT_PACKET) return interceptLevelEvent(msg)

            val isEntityPacket = className == SOUND_ENTITY_PACKET
            if (className != SOUND_PACKET && !isEntityPacket) return Outcome.Pass

            val worldId = playerWorlds[playerId] ?: return Outcome.Pass
            val sourceName = Reflect.noArgMethod(msg.javaClass, "getSource")
                ?.invoke(msg)?.toString()?.lowercase() ?: return Outcome.Pass
            if (sourceName in IGNORED_SOURCES) return Outcome.Pass
            if (sourceName == RECORDS_SOURCE && isMusicDisc(msg)) return Outcome.Pass

            val entity: Any?
            val position: Triple<Double, Double, Double>
            if (isEntityPacket) {
                val target = entityTarget(msg) ?: return Outcome.Pass
                entity = target.first
                position = target.second
            } else {
                entity = null
                position = soundPositionOf(msg) ?: return Outcome.Pass
            }
            val (x, y, z) = position

            val list = mufflers[worldId] ?: return Outcome.Pass
            if (list.isEmpty()) return Outcome.Pass

            val factor = muffleFactor(list, x, y, z) ?: return Outcome.Pass
            val currentVolume = volumeOf(msg) ?: return Outcome.Pass
            val newVolume = mutedVolume(currentVolume, factor) ?: return Outcome.Drop

            // 同一声音数据包会广播给多个玩家，必须新建数据包，避免共享修改。
            // 构造失败时只丢弃当前玩家的这一包（静音降级），绝不原地修改共享包；首次失败会记录一次警告。
            return cloneWithVolume(msg, isEntityPacket, entity, newVolume)
                ?.let(Outcome::Replace)
                ?: Outcome.Drop
        }

        /**
         * `ClientboundLevelEventPacket` 音效（发射器、门、铁砧等）由客户端在本地播放，包内没有音量字段，
         * 无法按比例衰减；命中消音器时直接丢弃该包（完全消音），粒子类事件不在处理范围。
         */
        private fun interceptLevelEvent(msg: Any): Outcome {
            val type = (Reflect.noArgMethod(msg.javaClass, "getType")?.invoke(msg) as? Number)?.toInt()
                ?: return Outcome.Pass
            if (!isSoundLevelEvent(type)) return Outcome.Pass

            val position = levelEventPosition(msg) ?: return Outcome.Pass
            val worldId = playerWorlds[playerId] ?: return Outcome.Pass
            val list = mufflers[worldId] ?: return Outcome.Pass
            if (list.isEmpty()) return Outcome.Pass

            val factor = muffleFactor(
                list, position.first, position.second, position.third,
            ) ?: return Outcome.Pass
            return if (factor < 1.0) Outcome.Drop else Outcome.Pass
        }

        private fun isSoundLevelEvent(type: Int): Boolean {
            if (type == LEVEL_EVENT_JUKEBOX_PLAY || type == LEVEL_EVENT_JUKEBOX_STOP) return false
            return (type in SOUND_LEVEL_EVENT_MIN..SOUND_LEVEL_EVENT_MAX) ||
                (type in SOUND_LEVEL_EVENT_ALT_MIN..SOUND_LEVEL_EVENT_ALT_MAX)
        }

        /** 包内 `Vec3` 已是方块中心坐标（如 `Vec3.atCenterOf`），无需再偏移 0.5。 */
        private fun levelEventPosition(msg: Any): Triple<Double, Double, Double>? {
            val pos = Reflect.noArgMethod(msg.javaClass, "getPos")?.invoke(msg) ?: return null
            val x = (Reflect.noArgMethod(pos.javaClass, "getX")?.invoke(pos) as? Number)?.toDouble() ?: return null
            val y = (Reflect.noArgMethod(pos.javaClass, "getY")?.invoke(pos) as? Number)?.toDouble() ?: return null
            val z = (Reflect.noArgMethod(pos.javaClass, "getZ")?.invoke(pos) as? Number)?.toDouble() ?: return null
            return Triple(x, y, z)
        }

        /**
         * 计算覆盖该位置的所有消音器的叠乘音量系数；范围内没有有效衰减时返回 null。
         * 每个产生衰减的消音器各乘一次 `(1 - 有效衰减比例)`，并为它安排冒烟粒子。
         */
        private fun muffleFactor(
            list: List<MufflerPoint>,
            x: Double,
            y: Double,
            z: Double,
        ): Double? {
            var factor = 1.0
            for (point in list) {
                val pointFactor = pointFactor(point, x, y, z) ?: continue
                factor *= pointFactor
                scheduleSmoke(point)
            }
            return if (factor >= 1.0) null else factor.coerceIn(0.0, 1.0)
        }

        /**
         * 单个消音器对指定位置声音的音量系数（1.0 = 无影响）；不在范围内或没有衰减时返回 null。
         *
         * 范围判定参照 ExU2 `BlockSoundMuffler#supressSound` 的 `grow(8, 8, 8)` AABB：
         * cube 模式下以声音位置为中心、各轴 ±radius（Chebyshev 距离）；sphere 模式沿用旧版欧氏球体。
         * 距离归一化 `t`：0 = 消音器中心，1 = 范围边界，仅在 `falloff: linear` 时使用。
         */
        private fun pointFactor(point: MufflerPoint, x: Double, y: Double, z: Double): Double? {
            val dx = abs(x - point.x)
            val dy = abs(y - point.y)
            val dz = abs(z - point.z)
            val t = when (point.shape) {
                VmuConfig.SoundMufflerShape.CUBE -> {
                    val axisDistance = max(dx, max(dy, dz))
                    if (axisDistance > point.radius) return null
                    axisDistance / point.radius
                }
                VmuConfig.SoundMufflerShape.SPHERE -> {
                    val distanceSq = dx * dx + dy * dy + dz * dz
                    if (distanceSq > point.radius * point.radius) return null
                    sqrt(distanceSq) / point.radius
                }
            }
            val strength = when (point.falloff) {
                VmuConfig.SoundMufflerFalloff.NONE -> 1.0
                VmuConfig.SoundMufflerFalloff.LINEAR -> (1.0 - t).coerceIn(0.0, 1.0)
            }
            val reduction = point.reduction * strength
            if (reduction <= 0.0) return null
            return 1.0 - reduction.coerceIn(0.0, 1.0)
        }

        private fun entityTarget(msg: Any): Pair<Any, Triple<Double, Double, Double>>? {
            val id = Reflect.noArgMethod(msg.javaClass, "getId")?.invoke(msg) as? Int ?: return null
            val level = Reflect.noArgMethod(serverPlayer.javaClass, "level")?.invoke(serverPlayer) ?: return null
            val getEntity = Reflect.method(level.javaClass, "getEntity", Int::class.javaPrimitiveType!!) ?: return null
            val entity = getEntity.invoke(level, id) ?: return null
            val x = Reflect.noArgMethod(entity.javaClass, "getX")?.invoke(entity) as? Double ?: return null
            val y = Reflect.noArgMethod(entity.javaClass, "getY")?.invoke(entity) as? Double ?: return null
            val z = Reflect.noArgMethod(entity.javaClass, "getZ")?.invoke(entity) as? Double ?: return null
            return entity to Triple(x, y, z)
        }

        private fun volumeOf(msg: Any): Float? =
            (Reflect.noArgMethod(msg.javaClass, "getVolume")?.invoke(msg) as? Number)?.toFloat()

        /**
         * 计算消音后的实际音量；返回 null 表示衰减后已低于阈值，应整包丢弃（完全消音）。
         *
         * 客户端把单条声音的增益限制在 0~1：数据包里的 `volume > 1` 只是按 `16 × volume`
         * 扩大可听范围，并不会让声音更响（音符盒固定用 3.0、爆炸等也大于 1）。
         * 因此必须先取「有效响度」`min(volume, 1)` 再乘衰减系数，
         * 否则音符盒只会从 1.0 降到 0.3（约 -10dB），达不到「单个消音器 = 听感 ×0.1」。
         */
        private fun mutedVolume(currentVolume: Float, factor: Double): Float? {
            val effective = currentVolume.coerceIn(0.0f, 1.0f)
            val volume = (effective * factor).toFloat()
            return if (volume < MUTE_THRESHOLD) null else volume
        }
    }

    /** 取声音事件 id（如 `minecraft:block.note_block.harp`），失败返回 null。 */
    private fun soundIdOf(msg: Any): String? {
        val holder = Reflect.noArgMethod(msg.javaClass, "getSound")?.invoke(msg) ?: return null
        val event = Reflect.noArgMethod(holder.javaClass, "value")?.invoke(holder) ?: return null
        val id = Reflect.noArgMethod(event.javaClass, "location")?.invoke(event)?.toString() ?: return null
        return id
    }

    /**
     * 判断声音是否为唱片（`music_disc.*`）。`records` 分类同时被音符盒使用，
     * 需要靠声音事件 id 区分；无法解析时按唱片处理（保守忽略）。
     */
    private fun isMusicDisc(msg: Any): Boolean {
        val id = soundIdOf(msg) ?: return true
        return id.substringAfter(':').startsWith(MUSIC_DISC_PREFIX)
    }

    /** 用新的音量构造一个同内容的数据包；失败返回 null 并仅在首次失败时记录警告。 */
    private fun cloneWithVolume(msg: Any, isEntityPacket: Boolean, entity: Any?, volume: Float): Any? {
        return try {
            val sound = Reflect.noArgMethod(msg.javaClass, "getSound")?.invoke(msg)
                ?: return failClone(msg, "缺少 getSound 方法")
            val source = Reflect.noArgMethod(msg.javaClass, "getSource")?.invoke(msg)
                ?: return failClone(msg, "缺少 getSource 方法")
            val pitch = (Reflect.noArgMethod(msg.javaClass, "getPitch")?.invoke(msg) as? Number)?.toFloat() ?: 1.0f
            val seed = (Reflect.noArgMethod(msg.javaClass, "getSeed")?.invoke(msg) as? Number)?.toLong() ?: 0L
            if (isEntityPacket) {
                val target = entity ?: return failClone(msg, "实体声音数据包缺少目标实体")
                val ctor = packetConstructor(msg.javaClass, entity = true)
                    ?: return failClone(msg, "未找到实体声音数据包构造器")
                ctor.newInstance(sound, source, target, volume, pitch, seed)
            } else {
                val pos = soundPositionOf(msg) ?: return failClone(msg, "缺少声音坐标")
                val ctor = packetConstructor(msg.javaClass, entity = false)
                    ?: return failClone(msg, "未找到声音数据包构造器")
                ctor.newInstance(sound, source, pos.first, pos.second, pos.third, volume, pitch, seed)
            }
        } catch (error: Throwable) {
            failClone(msg, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun failClone(msg: Any, reason: String): Any? {
        if (cloneFailureLogged.compareAndSet(false, true)) {
            VeryManyUtilitiesAddon.instance.logger.warning(
                "消音器构造替换声音数据包失败（${msg.javaClass.name}: $reason），被消音的声音将直接丢弃；请检查服务端版本与 Mojang 映射是否兼容"
            )
        }
        return null
    }

    private fun soundPositionOf(msg: Any): Triple<Double, Double, Double>? {
        val x = Reflect.noArgMethod(msg.javaClass, "getX")?.invoke(msg) as? Double ?: return null
        val y = Reflect.noArgMethod(msg.javaClass, "getY")?.invoke(msg) as? Double ?: return null
        val z = Reflect.noArgMethod(msg.javaClass, "getZ")?.invoke(msg) as? Double ?: return null
        return Triple(x, y, z)
    }

    private fun packetConstructor(clazz: Class<*>, entity: Boolean): Constructor<*>? {
        val cache = if (entity) entityPacketConstructors else staticPacketConstructors
        return cache.computeIfAbsent(clazz) { packetClass ->
            Optional.ofNullable(packetClass.constructors.firstOrNull { matchesConstructor(it, entity) })
        }.orElse(null)
    }

    private fun matchesConstructor(ctor: Constructor<*>, entity: Boolean): Boolean {
        val p = ctor.parameterTypes
        return if (entity) {
            p.size == 6 &&
                p[0].name.endsWith("Holder") &&
                p[1].name.endsWith("SoundSource") &&
                p[2].name.endsWith("Entity") &&
                p[3].name == "float" && p[4].name == "float" && p[5].name == "long"
        } else {
            p.size == 8 &&
                p[0].name.endsWith("Holder") &&
                p[1].name.endsWith("SoundSource") &&
                p[2].name == "double" && p[3].name == "double" && p[4].name == "double" &&
                p[5].name == "float" && p[6].name == "float" && p[7].name == "long"
        }
    }

    private fun scheduleSmoke(point: MufflerPoint) {
        val now = System.currentTimeMillis()
        // 快速路径：绝大多数声音都落在冷却窗口内，避免每条声音都分配 compute lambda。
        val previous = smokeCooldowns[point]
        if (previous != null && now - previous < SMOKE_COOLDOWN_MS) return
        var allowed = false
        smokeCooldowns.compute(point) { _, last ->
            if (last == null || now - last >= SMOKE_COOLDOWN_MS) {
                allowed = true
                now
            } else {
                last
            }
        }
        if (!allowed) return

        val plugin = VeryManyUtilitiesAddon.instance
        if (!plugin.isEnabled) return
        runCatching {
            plugin.server.scheduler.runTask(plugin, Runnable {
                val world = Bukkit.getWorld(point.worldId) ?: return@Runnable
                val chunkX = point.x.toInt() shr 4
                val chunkZ = point.z.toInt() shr 4
                if (!world.isChunkLoaded(chunkX, chunkZ)) return@Runnable
                world.spawnParticle(
                    Particle.LARGE_SMOKE,
                    point.x, point.y + 0.6, point.z,
                    1, 0.08, 0.05, 0.08, 0.01,
                )
            })
        }
    }

    // ---- 反射缓存 ----

    private val staticPacketConstructors = ConcurrentHashMap<Class<*>, Optional<Constructor<*>>>()
    private val entityPacketConstructors = ConcurrentHashMap<Class<*>, Optional<Constructor<*>>>()

    private object Reflect {
        private val methodCaches = ConcurrentHashMap<Class<*>, Map<String, Method>>()
        private val paramMethodCaches = ConcurrentHashMap<String, Optional<Method>>()

        fun playerHandle(player: Player): Any? = runCatching {
            player.javaClass.methods
                .firstOrNull {
                    it.name == "getHandle" && it.parameterCount == 0 &&
                        it.returnType.name.endsWith("ServerPlayer")
                }
                ?.invoke(player)
        }.getOrNull()

        fun field(clazz: Class<*>, name: String): Field? {
            var current: Class<*>? = clazz
            while (current != null) {
                try {
                    return current.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: NoSuchFieldException) {
                    current = current.superclass
                }
            }
            return null
        }

        fun noArgMethod(clazz: Class<*>, name: String): Method? =
            methodCaches.computeIfAbsent(clazz) { c ->
                val methods = HashMap<String, Method>()
                var current: Class<*>? = c
                while (current != null) {
                    for (method in current.declaredMethods) {
                        if (method.parameterCount == 0) {
                            methods.putIfAbsent(method.name, method)
                        }
                    }
                    current = current.superclass
                }
                for (method in c.methods) {
                    if (method.parameterCount == 0) {
                        methods.putIfAbsent(method.name, method)
                    }
                }
                methods
            }[name]

        fun method(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
            val cacheKey = "${clazz.name}#$name(${params.joinToString(",") { it.name }})"
            return paramMethodCaches.computeIfAbsent(cacheKey) {
                Optional.ofNullable(runCatching { clazz.getMethod(name, *params) }.getOrNull())
            }.orElse(null)
        }
    }
}

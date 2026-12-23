package io.github.verymanyutilites.sound

import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuConfig
import io.github.verymanyutilites.block.SoundMufflerBlock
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

/**
 * 消音器管理器：维护已放置的消音器位置，并为每个在线玩家的 Netty 连接注入出站拦截器。
 *
 * 拦截 `ClientboundSoundPacket`（固定坐标声音）、`ClientboundSoundEntityPacket`（实体声音）
 * 与 `ClientboundLevelEventPacket`（客户端本地播放的方块/环境音效，如发射器），
 * 把音量按 [VmuConfig.SoundMufflerSettings.reduction] 衰减。
 *
 * 衰减方式参考 ExU 1.7.10 的 `EventHandlerClient#soundMufflerPlay`：
 * 以声音位置为中心、半径 8 格（欧氏距离）内每个消音器都会把音量除以 10（`SoundMuffled#getVolume`），
 * 因此多个消音器效果叠乘（2 个 ×0.01，3 个 ×0.001 …），而不是取最强。
 *
 * 客户端把单条声音的增益限制在 0~1（数据包里的 `volume > 1` 只扩大可听范围，不会更响），
 * 所以衰减时先取有效响度 `min(volume, 1)` 再乘系数，保证「单个消音器 = 听感 ×0.1」；
 * 衰减后低于 `mute-threshold`（默认 0.02）的声音整包丢弃，即完全消音。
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

    private const val HANDLER_NAME = "verymanyutilites_sound_muffler"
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
    private const val DEFAULT_MUTE_THRESHOLD = 0.02f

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
        val radiusSq: Double,
        val reduction: Double,
        val smoke: Boolean,
    )

    private val mufflers = ConcurrentHashMap<UUID, CopyOnWriteArrayList<MufflerPoint>>()
    private val playerWorlds = ConcurrentHashMap<UUID, UUID>()
    private val smokeCooldowns = ConcurrentHashMap<MufflerPoint, Long>()

    /** 衰减后低于该音量的声音整包丢弃（完全消音），由配置文件 `mute-threshold` 决定。 */
    @Volatile
    private var muteThreshold: Float = DEFAULT_MUTE_THRESHOLD

    /** 是否输出消音明细日志（配置文件 `debug`）。 */
    @Volatile
    private var debugLogging: Boolean = false

    fun initialize(plugin: VeryManyUtilitesAddon) {
        plugin.server.pluginManager.registerEvents(this, plugin)
        val settings = VmuConfig.soundMuffler
        muteThreshold = settings.muteThreshold.toFloat()
        debugLogging = settings.debug
        // 兼容 /reload 或热启用：给已经在线的玩家补注入。
        plugin.server.onlinePlayers.forEach { player ->
            playerWorlds[player.uniqueId] = player.world.uid
            plugin.server.scheduler.runTask(plugin, Runnable { inject(player) })
        }
    }

    fun shutdown() {
        val plugin = VeryManyUtilitesAddon.instance
        plugin.server.onlinePlayers.forEach { uninjectSafely(it) }
        playerWorlds.clear()
        mufflers.clear()
        smokeCooldowns.clear()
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
            radiusSq = settings.radius * settings.radius,
            reduction = settings.reduction,
            smoke = settings.smoke,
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
        VeryManyUtilitesAddon.instance.server.scheduler.runTask(VeryManyUtilitesAddon.instance, Runnable {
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
            VeryManyUtilitesAddon.instance.logger.warning(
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
            } catch (_: Throwable) {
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
            if (debugLogging) logMuffle(msg, currentVolume, newVolume)

            // 同一声音数据包会广播给多个玩家，必须新建数据包，避免共享修改。
            val cloned = cloneWithVolume(msg, isEntityPacket, entity, newVolume)
            if (cloned != null) return Outcome.Replace(cloned)

            // 构造失败时退回原地修改音量。
            val field = volumeField(msg) ?: return Outcome.Pass
            return try {
                field.setFloat(msg, newVolume)
                Outcome.Pass
            } catch (_: Throwable) {
                Outcome.Drop
            }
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

        private fun levelEventPosition(msg: Any): Triple<Double, Double, Double>? {
            val pos = Reflect.noArgMethod(msg.javaClass, "getPos")?.invoke(msg) ?: return null
            val x = (Reflect.noArgMethod(pos.javaClass, "getX")?.invoke(pos) as? Number)?.toDouble() ?: return null
            val y = (Reflect.noArgMethod(pos.javaClass, "getY")?.invoke(pos) as? Number)?.toDouble() ?: return null
            val z = (Reflect.noArgMethod(pos.javaClass, "getZ")?.invoke(pos) as? Number)?.toDouble() ?: return null
            return Triple(x + 0.5, y + 0.5, z + 0.5)
        }

        /**
         * 计算覆盖该位置的所有消音器的叠乘音量系数；没有消音器覆盖（或衰减为 0）时返回 null。
         * 每个覆盖的消音器按 ExU 1.7.10 的方式各自乘一次 `(1 - reduction)`，并为它安排冒烟粒子。
         */
        private fun muffleFactor(
            list: List<MufflerPoint>,
            x: Double,
            y: Double,
            z: Double,
        ): Double? {
            var factor = 1.0
            var covered = false
            for (point in list) {
                val dx = x - point.x
                val dy = y - point.y
                val dz = z - point.z
                if (dx * dx + dy * dy + dz * dz <= point.radiusSq) {
                    covered = true
                    factor *= (1.0 - point.reduction).coerceIn(0.0, 1.0)
                    scheduleSmoke(point)
                }
            }
            if (!covered || factor >= 1.0) return null
            return factor.coerceIn(0.0, 1.0)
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
            return if (volume < muteThreshold) null else volume
        }

        /** 调试用：输出被消音的声音与衰减前后的音量。 */
        private fun logMuffle(msg: Any, before: Float, after: Float) {
            val id = soundIdOf(msg) ?: "?"
            runCatching {
                VeryManyUtilitesAddon.instance.logger.info(
                    "[消音器] $id 音量 $before → $after"
                )
            }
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

    /** 用新的音量构造一个同内容的数据包；失败返回 null。 */
    private fun cloneWithVolume(msg: Any, isEntityPacket: Boolean, entity: Any?, volume: Float): Any? {
        return runCatching {
            val sound = Reflect.noArgMethod(msg.javaClass, "getSound")?.invoke(msg) ?: return null
            val source = Reflect.noArgMethod(msg.javaClass, "getSource")?.invoke(msg) ?: return null
            val pitch = (Reflect.noArgMethod(msg.javaClass, "getPitch")?.invoke(msg) as? Number)?.toFloat() ?: 1.0f
            val seed = (Reflect.noArgMethod(msg.javaClass, "getSeed")?.invoke(msg) as? Number)?.toLong() ?: 0L
            if (isEntityPacket) {
                val target = entity ?: return null
                val ctor = packetConstructor(msg.javaClass, entity = true) ?: return null
                ctor.newInstance(sound, source, target, volume, pitch, seed)
            } else {
                val pos = soundPositionOf(msg) ?: return null
                val ctor = packetConstructor(msg.javaClass, entity = false) ?: return null
                ctor.newInstance(sound, source, pos.first, pos.second, pos.third, volume, pitch, seed)
            }
        }.getOrNull()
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
        if (!point.smoke) return
        val now = System.currentTimeMillis()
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

        val plugin = VeryManyUtilitesAddon.instance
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

    private val volumeFields = ConcurrentHashMap<Class<*>, Field>()
    private val missingVolumeFields = ConcurrentHashMap.newKeySet<Class<*>>()
    private val staticPacketConstructors = ConcurrentHashMap<Class<*>, Optional<Constructor<*>>>()
    private val entityPacketConstructors = ConcurrentHashMap<Class<*>, Optional<Constructor<*>>>()

    private fun volumeField(msg: Any): Field? {
        val clazz = msg.javaClass
        if (clazz in missingVolumeFields) return null
        volumeFields[clazz]?.let { return it }
        val field = runCatching {
            clazz.getDeclaredField("volume").apply { isAccessible = true }
        }.getOrNull()
        if (field == null) {
            missingVolumeFields.add(clazz)
        } else {
            volumeFields[clazz] = field
        }
        return field
    }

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

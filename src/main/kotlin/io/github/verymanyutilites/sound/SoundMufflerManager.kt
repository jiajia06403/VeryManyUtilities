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
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 消音器管理器：维护已放置的消音器位置，并为每个在线玩家的 Netty 连接注入出站拦截器。
 *
 * 拦截 `ClientboundSoundPacket`（固定坐标声音）与 `ClientboundSoundEntityPacket`（实体声音），
 * 把音量按 [VmuConfig.SoundMufflerSettings.reduction] 衰减；多个消音器覆盖同一位置时衰减相乘。
 * 音乐 / 唱片 / 界面 / 语音 / 天气 / 总音量不受影响。
 *
 * 位置缓存在并发容器里，Netty 线程只读缓存，不直接访问 Bukkit 世界 API；
 * 烟雾粒子通过主线程任务生成。
 */
object SoundMufflerManager : Listener {

    private const val HANDLER_NAME = "verymanyutilites_sound_muffler"
    private const val SOUND_PACKET = "net.minecraft.network.protocol.game.ClientboundSoundPacket"
    private const val SOUND_ENTITY_PACKET = "net.minecraft.network.protocol.game.ClientboundSoundEntityPacket"

    /** 不受消音器影响的声音类别（小写枚举名）。 */
    private val IGNORED_SOURCES = setOf("master", "music", "records", "voice", "ui", "weather")

    private data class MufflerPoint(
        val worldId: UUID,
        val x: Double,
        val y: Double,
        val z: Double,
        val radiusSq: Double,
        val reduction: Double,
        val smoke: Boolean,
        val smokeCooldownMs: Long,
    )

    private val mufflers = ConcurrentHashMap<UUID, CopyOnWriteArrayList<MufflerPoint>>()
    private val playerWorlds = ConcurrentHashMap<UUID, UUID>()
    private val smokeCooldowns = ConcurrentHashMap<MufflerPoint, Long>()

    fun initialize(plugin: VeryManyUtilitesAddon) {
        plugin.server.pluginManager.registerEvents(this, plugin)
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is SoundMufflerBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is SoundMufflerBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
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
            smokeCooldownMs = settings.smokeCooldownTicks * 50L,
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

    private class SoundMufflerChannelHandler(
        private val playerId: UUID,
        private val serverPlayer: Any,
    ) : ChannelDuplexHandler() {

        override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
            val drop = try {
                intercept(msg)
            } catch (_: Throwable) {
                false
            }
            if (drop) {
                // 丢弃数据包时仍需完成 promise，避免调用方挂起。
                promise.setSuccess()
                return
            }
            super.write(ctx, msg, promise)
        }

        /** 返回 true 表示该声音应完全丢弃（衰减后音量为 0 或无法改写音量）。 */
        private fun intercept(msg: Any): Boolean {
            val className = msg.javaClass.name
            val isEntityPacket = className == SOUND_ENTITY_PACKET
            if (className != SOUND_PACKET && !isEntityPacket) return false

            val worldId = playerWorlds[playerId] ?: return false
            val sourceName = Reflect.noArgMethod(msg.javaClass, "getSource")?.invoke(msg)?.toString()?.lowercase()
                ?: return false
            if (sourceName in IGNORED_SOURCES) return false

            val position = (if (isEntityPacket) entityPosition(msg) else soundPosition(msg)) ?: return false
            val (x, y, z) = position

            val list = mufflers[worldId] ?: return false
            if (list.isEmpty()) return false

            var factor = 1.0
            var smokePoint: MufflerPoint? = null
            for (point in list) {
                val dx = x - point.x
                val dy = y - point.y
                val dz = z - point.z
                if (dx * dx + dy * dy + dz * dz <= point.radiusSq) {
                    factor *= (1.0 - point.reduction).coerceIn(0.0, 1.0)
                    if (smokePoint == null) smokePoint = point
                }
            }
            if (factor >= 1.0) return false

            if (smokePoint != null) scheduleSmoke(smokePoint)

            val currentVolume = volumeField(msg)?.getFloat(msg) ?: return true
            val newVolume = (currentVolume * factor).toFloat()
            if (newVolume <= 0.0001f) return true
            val field = volumeField(msg) ?: return true
            return try {
                field.setFloat(msg, newVolume)
                false
            } catch (_: Throwable) {
                true
            }
        }

        private fun soundPosition(msg: Any): Triple<Double, Double, Double>? {
            return runCatching {
                val x = Reflect.noArgMethod(msg.javaClass, "getX")?.invoke(msg) as? Double ?: return null
                val y = Reflect.noArgMethod(msg.javaClass, "getY")?.invoke(msg) as? Double ?: return null
                val z = Reflect.noArgMethod(msg.javaClass, "getZ")?.invoke(msg) as? Double ?: return null
                Triple(x, y, z)
            }.getOrNull()
        }

        private fun entityPosition(msg: Any): Triple<Double, Double, Double>? {
            return runCatching {
                val id = Reflect.noArgMethod(msg.javaClass, "getId")?.invoke(msg) as? Int ?: return null
                val level = Reflect.noArgMethod(serverPlayer.javaClass, "level")?.invoke(serverPlayer) ?: return null
                val getEntity = Reflect.method(level.javaClass, "getEntity", Int::class.javaPrimitiveType!!) ?: return null
                val entity = getEntity.invoke(level, id) ?: return null
                val x = Reflect.noArgMethod(entity.javaClass, "getX")?.invoke(entity) as? Double ?: return null
                val y = Reflect.noArgMethod(entity.javaClass, "getY")?.invoke(entity) as? Double ?: return null
                val z = Reflect.noArgMethod(entity.javaClass, "getZ")?.invoke(entity) as? Double ?: return null
                Triple(x, y, z)
            }.getOrNull()
        }
    }

    private fun scheduleSmoke(point: MufflerPoint) {
        if (!point.smoke || point.smokeCooldownMs <= 0L) return
        val now = System.currentTimeMillis()
        var allowed = false
        smokeCooldowns.compute(point) { _, last ->
            if (last == null || now - last >= point.smokeCooldownMs) {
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
                    4, 0.2, 0.15, 0.2, 0.02,
                )
            })
        }
    }

    // ---- 反射缓存 ----

    private val volumeFields = ConcurrentHashMap<Class<*>, Field>()
    private val missingVolumeFields = ConcurrentHashMap.newKeySet<Class<*>>()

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
        private val paramMethodCaches = ConcurrentHashMap<String, java.util.Optional<Method>>()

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
                java.util.Optional.ofNullable(runCatching { clazz.getMethod(name, *params) }.getOrNull())
            }.orElse(null)
        }
    }
}

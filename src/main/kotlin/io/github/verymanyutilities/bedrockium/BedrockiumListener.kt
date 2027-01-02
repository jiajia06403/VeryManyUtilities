package io.github.verymanyutilities.bedrockium

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageAbortEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

/**
 * 基岩 / 基岩锭的两类行为：
 *
 * 1. **背包负重**：每 20 tick 检查在线玩家背包（含盔甲 / 副手），只要拥有基岩、基岩锭或基岩块，
 *    就刷新缓慢 IV（默认 2 秒，移出背包后自然消退），并按 `noise-chance` 几率向该玩家播放洞穴噪音。
 * 2. **毁灭之镐破坏基岩**：原版基岩无法定义客户端挖掘速度，这里用服务端计时模拟
 *    「无附魔钻石镐挖黑曜石」的时长（默认 188 tick ≈ 9.4 秒），期间向挖掘者发送裂纹进度；
 *    完成时触发 [BlockBreakEvent] 后把基岩变为空气并掉落 1 个基岩（普通毁灭之镐与
 *    莫比乌斯变体 `mobius_destruction_pickaxe` 均可）。松手、切换物品、移开视线或离开
 *    都会中止计时。
 */
object BedrockiumListener : Listener {

    /** 背包效果检查间隔（tick）。 */
    private const val EFFECT_INTERVAL_TICKS = 20L

    /** 破坏基岩时允许的最大距离（格）。 */
    private const val MAX_BREAK_DISTANCE = 6.0

    /** 裂纹进度包 / 击中音效的发送间隔（tick）。 */
    private const val PROGRESS_INTERVAL_TICKS = 4

    private data class MiningSession(val block: Block, var ticks: Int = 0)

    private var plugin: VeryManyUtilitiesAddon? = null
    private var effectTask: BukkitTask? = null
    private var miningTask: BukkitTask? = null
    private val sessions = HashMap<UUID, MiningSession>()
    private val random = ThreadLocalRandom.current()

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        this.plugin = plugin
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        sessions.clear()
        effectTask?.cancel()
        effectTask = plugin.server.scheduler.runTaskTimer(
            plugin,
            Runnable { checkInventoryEffects() },
            EFFECT_INTERVAL_TICKS,
            EFFECT_INTERVAL_TICKS,
        )
        miningTask?.cancel()
        miningTask = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tickMining() }, 1L, 1L)
    }

    fun shutdown() {
        effectTask?.cancel()
        miningTask?.cancel()
        effectTask = null
        miningTask = null
        sessions.clear()
        HandlerList.unregisterAll(this)
    }

    // ---------------------------------------------------------------------
    // 背包负重：缓慢 IV + 随机噪音
    // ---------------------------------------------------------------------
    private fun checkInventoryEffects() {
        val config = BedrockiumConfig.settings
        for (player in Bukkit.getOnlinePlayers()) {
            if (player.isDead || player.gameMode == GameMode.SPECTATOR) continue
            if (!carriesBedrock(player)) continue
            player.addPotionEffect(
                PotionEffect(
                    PotionEffectType.SLOWNESS,
                    config.slownessDurationTicks,
                    config.slownessAmplifier,
                    false,
                    false,
                    true,
                )
            )
            if (random.nextDouble() < config.noiseChance) {
                player.playSound(
                    player.location,
                    Sound.AMBIENT_CAVE,
                    SoundCategory.AMBIENT,
                    config.noiseVolume,
                    config.noisePitch,
                )
            }
        }
    }

    private fun carriesBedrock(player: Player): Boolean =
        player.inventory.contents.any { stack ->
            RebarItem.isRebarItem(stack, VmuKeys.BEDROCK) ||
                RebarItem.isRebarItem(stack, VmuKeys.BEDROCKIUM_INGOT) ||
                RebarItem.isRebarItem(stack, VmuKeys.BEDROCKIUM_BLOCK)
        }

    // ---------------------------------------------------------------------
    // 毁灭之镐破坏基岩
    // ---------------------------------------------------------------------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockDamage(event: BlockDamageEvent) {
        if (event.block.type != Material.BEDROCK) return
        val player = event.player
        if (player.gameMode != GameMode.SURVIVAL && player.gameMode != GameMode.ADVENTURE) return
        if (!isDestructionPickaxe(event.itemInHand)) return
        if (RebarRegistry.ITEMS[VmuKeys.BEDROCK] == null) return

        val existing = sessions[player.uniqueId]
        if (existing != null && existing.block == event.block) return
        existing?.let {
            if (it.block.world == player.world) player.sendBlockDamage(it.block.location, 0f)
        }
        sessions[player.uniqueId] = MiningSession(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockDamageAbort(event: BlockDamageAbortEvent) {
        val session = sessions[event.player.uniqueId] ?: return
        if (session.block != event.block) return
        sessions.remove(event.player.uniqueId)
        event.player.sendBlockDamage(session.block.location, 0f)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        sessions.remove(event.player.uniqueId)
    }

    @EventHandler
    fun onDeath(event: PlayerDeathEvent) {
        sessions.remove(event.entity.uniqueId)
    }

    /**
     * 普通毁灭之镐（`destruction_pickaxe`）与莫比乌斯变体（独立的 `*_destruction_pickaxe`
     * key，或旧版共用普通 key 的产物）均可破坏基岩；按 key 名称兼容全部形态。
     */
    private fun isDestructionPickaxe(stack: ItemStack?): Boolean {
        val key = RebarItemSchema.fromStack(stack)?.key ?: return false
        if (key.namespace != VmuKeys.DESTRUCTION_PICKAXE.namespace) return false
        val name = key.key
        return name == VmuKeys.DESTRUCTION_PICKAXE.key || name.endsWith("_destruction_pickaxe")
    }

    private fun tickMining() {
        if (sessions.isEmpty()) return
        val totalTicks = BedrockiumConfig.settings.bedrockBreakTicks.coerceAtLeast(1)
        val iterator = sessions.entries.iterator()
        while (iterator.hasNext()) {
            val (uuid, session) = iterator.next()
            val player = Bukkit.getPlayer(uuid)
            if (!isValidSession(player, session)) {
                iterator.remove()
                if (player != null && player.world == session.block.world) {
                    player.sendBlockDamage(session.block.location, 0f)
                }
                continue
            }
            session.ticks++
            val progress = (session.ticks.toFloat() / totalTicks).coerceIn(0f, 1f)
            if (session.ticks % PROGRESS_INTERVAL_TICKS == 0) {
                player!!.sendBlockDamage(session.block.location, progress)
                player.playSound(
                    session.block.location.toCenterLocation(),
                    Sound.BLOCK_STONE_HIT,
                    SoundCategory.BLOCKS,
                    0.25f,
                    0.5f,
                )
            }
            if (session.ticks >= totalTicks) {
                iterator.remove()
                breakBedrock(player!!, session.block)
            }
        }
    }

    private fun isValidSession(player: Player?, session: MiningSession): Boolean {
        if (player == null || !player.isOnline || player.isDead) return false
        if (player.gameMode != GameMode.SURVIVAL && player.gameMode != GameMode.ADVENTURE) return false
        val block = session.block
        if (player.world != block.world) return false
        if (!block.world.isChunkLoaded(block.x shr 4, block.z shr 4)) return false
        if (block.type != Material.BEDROCK) return false
        if (!isDestructionPickaxe(player.inventory.itemInMainHand)) return false
        val center = block.location.toCenterLocation()
        if (center.distanceSquared(player.eyeLocation) > MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE) return false
        if (player.getTargetBlockExact(MAX_BREAK_DISTANCE.toInt()) != block) return false
        return true
    }

    private fun breakBedrock(player: Player, block: Block) {
        if (block.type != Material.BEDROCK) return
        val breakEvent = BlockBreakEvent(block, player)
        Bukkit.getPluginManager().callEvent(breakEvent)
        player.sendBlockDamage(block.location, 0f)
        if (breakEvent.isCancelled) return

        val world = block.world
        val center = block.location.toCenterLocation()
        val bedrockData = Material.BEDROCK.createBlockData()
        block.setType(Material.AIR, true)
        world.playSound(center, Sound.BLOCK_STONE_BREAK, SoundCategory.BLOCKS, 1.0f, 0.5f)
        world.spawnParticle(Particle.BLOCK, center, 24, 0.35, 0.35, 0.35, 0.0, bedrockData)

        if (!breakEvent.isDropItems) return
        val drop = RebarRegistry.ITEMS[VmuKeys.BEDROCK]?.createNewItemStack() ?: return
        world.dropItemNaturally(center, drop)
    }

}

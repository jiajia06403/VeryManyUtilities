package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilites.VeryManyUtilitesAddon
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.ConcurrentHashMap

/**
 * 锥刺管理器：维护已加载的 [SpikesBlock]，按配置的间隔对站在锥刺上的活体造成周期伤害。
 *
 * 伤害使用无攻击者的 [DamageType.CACTUS]（仙人掌类）伤害来源并附带伤害位置，
 * 不产生攻击者击退，也不会把击杀归属给任何玩家，死亡信息为“被刺死”。
 */
object SpikesManager : Listener {

    /** 当前已加载的锥刺方块。 */
    private val activeBlocks = ConcurrentHashMap.newKeySet<SpikesBlock>()

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        task = null
        activeBlocks.clear()
        // 兼容 /reload 或热启用：把已经加载的锥刺方块纳入管理。
        BlockStorage.loadedRebarBlocks.filterIsInstance<SpikesBlock>().forEach(activeBlocks::add)

        plugin.server.pluginManager.registerEvents(this, plugin)

        val interval = SpikesConfig.settings.intervalTicks
        task = plugin.server.scheduler.runTaskTimer(
            plugin,
            Runnable { applySpikeDamage() },
            interval,
            interval,
        )
    }

    fun shutdown() {
        task?.cancel()
        task = null
        activeBlocks.clear()
    }

    // ---- 锥刺方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.add(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.add(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.remove(block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        val block = event.rebarBlock
        if (block is SpikesBlock) activeBlocks.remove(block)
    }

    // ---- 周期伤害 ----

    private fun applySpikeDamage() {
        if (activeBlocks.isEmpty()) return
        val settings = SpikesConfig.settings
        if (settings.damage <= 0.0) return

        for (spikes in activeBlocks) {
            if (!spikes.isChunkLoaded) continue
            val block = spikes.block
            if (block.type != Material.POLISHED_BLACKSTONE_SLAB) continue

            val world = block.world
            val center = Location(world, block.x + 0.5, block.y + 0.5, block.z + 0.5)
            val entities = world.getNearbyLivingEntities(center, SEARCH_RADIUS, SEARCH_RADIUS, SEARCH_RADIUS)
            var damagedAny = false

            for (entity in entities) {
                if (!isOnSpikes(entity, block)) continue
                if (!canBeDamaged(entity)) continue

                val source = DamageSource.builder(DamageType.CACTUS)
                    .withDamageLocation(center)
                    .build()

                // 默认受伤冷却为 20 tick；把冷却压到 10 tick 以内，保证配置的间隔（默认 10 tick）
                // 每次都能稳定生效，而不是被原版无敌帧吞掉。
                if (entity.noDamageTicks > DAMAGE_COOLDOWN_TICKS) {
                    entity.noDamageTicks = DAMAGE_COOLDOWN_TICKS
                }
                val healthBefore = entity.health
                val noDamageTicksBefore = entity.noDamageTicks
                entity.damage(settings.damage, source)
                if (entity.health < healthBefore || entity.noDamageTicks > noDamageTicksBefore) {
                    damagedAny = true
                }
            }

            if (!damagedAny) continue
            if (settings.particle) {
                world.spawnParticle(
                    Particle.CRIT,
                    block.x + 0.5, block.y + 0.8, block.z + 0.5,
                    5, 0.22, 0.15, 0.22, 0.05,
                )
            }
            if (settings.sound) {
                world.playSound(
                    center,
                    Sound.BLOCK_POINTED_DRIPSTONE_HIT,
                    SoundCategory.BLOCKS,
                    0.7f,
                    1.25f,
                )
            }
        }
    }

    /** 实体碰撞箱底部（脚部）落在台阶顶面附近，且水平方向与方块范围重叠。 */
    private fun isOnSpikes(entity: LivingEntity, block: Block): Boolean {
        val box = entity.boundingBox
        if (box.minY < block.y + FOOT_MIN_OFFSET) return false
        if (box.minY > block.y + FOOT_MAX_OFFSET) return false
        return box.maxX > block.x && box.minX < block.x + 1.0 &&
            box.maxZ > block.z && box.minZ < block.z + 1.0
    }

    private fun canBeDamaged(entity: LivingEntity): Boolean {
        if (entity.isDead || !entity.isValid) return false
        if (entity is Player) {
            if (!entity.isOnline) return false
            val mode = entity.gameMode
            if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return false
        }
        return true
    }

    /** 以方块中心为球心、足以覆盖方块上方实体的搜索半径（格）。 */
    private const val SEARCH_RADIUS = 1.5

    /** 脚部最低高度：台阶顶面在方块 y + 0.5 处，允许一定误差。 */
    private const val FOOT_MIN_OFFSET = 0.4

    /** 脚部最高高度：允许跳跃经过锥刺上方时仍被判定命中。 */
    private const val FOOT_MAX_OFFSET = 1.05

    /** 周期伤害前把原版受伤冷却压到的上限（tick）。 */
    private const val DAMAGE_COOLDOWN_TICKS = 10
}

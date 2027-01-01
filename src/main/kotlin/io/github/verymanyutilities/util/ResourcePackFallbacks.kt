package io.github.verymanyutilities.util

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.config.RebarConfig
import io.github.pylonmc.rebar.resourcepack.block.BlockTextureEngine.hasCustomBlockTextures
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.spikes.SpikesBlock
import io.github.verymanyutilities.torch.MagnumTorchBlock
import io.github.verymanyutilities.trash.TrashCanBlock
import io.github.verymanyutilities.trash.TrashCanEnergyBlock
import io.github.verymanyutilities.trash.TrashCanFluidBlock
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.scheduler.BukkitTask
import java.util.UUID

/**
 * 屏障载体方块（锥刺 / 卓越火炬 / 垃圾桶）的「无资源包回退外观」协调器。
 *
 * 这类方块的物理载体是不可见的 BARRIER，放置外观由两套互斥的呈现方式组成：
 * - **资源包模型**：Rebar 方块贴图实体（基于 packet 的虚拟 ItemDisplay），只会发给
 *   「服务器启用方块贴图 && 玩家 `custom_block_textures` 开启」的玩家；
 * - **回退展示实体**：随方块持久化的原版材质 [org.bukkit.entity.BlockDisplay]，
 *   形状与资源包模型一致，供其余玩家观看。
 *
 * 两套外观对同一个玩家绝不同时出现：[ResourcePackFallbacks] 在展示实体生成 / 区块加载、
 * 玩家上线，以及检测到玩家切换 `custom_block_textures`（Rebar 指南设置页，轮询检测）时，
 * 按 [seesCustomBlockTextures] 用 Paper 的
 * [Player.hideEntity] / [Player.showEntity] 逐玩家切换回退实体的可见性。
 */
object ResourcePackFallbacks : Listener {

    private var task: BukkitTask? = null

    /** 玩家上次轮询时的自定义贴图开关值，用于检测玩家在指南设置页中的切换。 */
    private val lastKnownSetting = HashMap<UUID, Boolean>()

    fun initialize() {
        HandlerList.unregisterAll(this)
        val plugin = VeryManyUtilitiesAddon.instance
        plugin.server.pluginManager.registerEvents(this, plugin)
        // 玩家可在 Rebar 指南的「资源包」设置页随时切换 custom_block_textures（无对应事件），
        // 低频轮询检测变化并在变化时刷新该玩家的回退实体可见性。
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { pollSettingChanges() }, 20L, 20L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        lastKnownSetting.clear()
        HandlerList.unregisterAll(this)
    }

    /**
     * 该玩家是否能看到资源包自定义方块模型（即 Rebar 贴图实体是否对他生效）。
     * 服务器整体关闭方块贴图（`RebarConfig.BlockTextureConfig.ENABLED`）时恒为 false，
     * 所有玩家都看回退外观。
     */
    fun seesCustomBlockTextures(player: Player): Boolean =
        RebarConfig.BlockTextureConfig.ENABLED && player.hasCustomBlockTextures

    /** 对所有在线玩家按其设置切换单个回退展示实体的可见性。 */
    fun applyVisibility(display: Display) {
        val plugin = VeryManyUtilitiesAddon.instance
        for (player in plugin.server.onlinePlayers) {
            applyVisibility(player, display)
        }
    }

    /** 对单个玩家切换单个回退展示实体的可见性。 */
    fun applyVisibility(player: Player, display: Display) {
        val plugin = VeryManyUtilitiesAddon.instance
        if (seesCustomBlockTextures(player)) {
            player.hideEntity(plugin, display)
        } else {
            player.showEntity(plugin, display)
        }
    }

    /** 玩家上线：对所有已加载方块的回退展示实体重新应用该玩家的可见性（hide 名单不跨会话保留）。 */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        lastKnownSetting[event.player.uniqueId] = seesCustomBlockTextures(event.player)
        refreshAllFor(event.player)
    }

    /** 对单个玩家刷新所有已加载方块回退展示实体的可见性。 */
    private fun refreshAllFor(player: Player) {
        for (holder in allHolders()) {
            for (display in holder.fallbackDisplayEntities()) {
                applyVisibility(player, display)
            }
        }
    }

    /** 检测玩家在指南设置页切换了 custom_block_textures 的情况并刷新其可见性。 */
    private fun pollSettingChanges() {
        val plugin = VeryManyUtilitiesAddon.instance
        for (player in plugin.server.onlinePlayers) {
            val current = seesCustomBlockTextures(player)
            val previous = lastKnownSetting.put(player.uniqueId, current)
            if (previous != null && previous != current) {
                refreshAllFor(player)
            }
        }
    }

    /** 当前已加载、带回退展示实体的方块（锥刺、卓越火炬、三种垃圾桶）。 */
    private fun allHolders(): List<ResourcePackFallbackHolder> =
        listOf(
            SpikesBlock::class.java,
            MagnumTorchBlock::class.java,
            TrashCanBlock::class.java,
            TrashCanFluidBlock::class.java,
            TrashCanEnergyBlock::class.java,
        ).flatMap { BlockStorage.getByType(it) }
            .filterIsInstance<ResourcePackFallbackHolder>()
}

/**
 * 由携带回退展示实体的方块实现：把已登记的回退展示实体交给 [ResourcePackFallbacks]
 * 做逐玩家可见性切换。
 */
interface ResourcePackFallbackHolder {

    /** 该方块当前已加载的全部回退展示实体（可能为空，例如区块尚未加载）。 */
    fun fallbackDisplayEntities(): List<Display>

    /** 对所有在线玩家重新应用本方块回退展示实体的可见性。 */
    fun applyFallbackVisibility() {
        for (display in fallbackDisplayEntities()) {
            ResourcePackFallbacks.applyVisibility(display)
        }
    }
}

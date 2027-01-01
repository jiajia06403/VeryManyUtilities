package io.github.verymanyutilities.block

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer

/**
 * 天使方块：没有额外状态，所有特殊行为集中在放置（[io.github.verymanyutilities.item.AngelBlockItem]）
 * 与左键瞬间破坏（[AngelBlockBreakListener]）上。
 */
class AngelBlockBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context) {

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )

    override fun getPickItem(player: Player, includeData: Boolean): ItemStack? =
        defaultItem?.createNewItemStack() ?: super.getPickItem(player, includeData)
}

/**
 * 天使方块左键：取消原版挖掘流程，瞬间移除方块并把物品直接塞进破坏者背包（放不下才掉在脚下）。
 *
 * 破坏走 [BlockStorage.breakBlock]，因此 `PreRebarBlockBreakEvent` 等 Rebar 系保护事件仍然生效。
 * 使用 `BlockDamageEvent` 而不是 `BlockBreakEvent`，是为了在方块真正被原版移除前接管，
 * 才能阻止原版把掉落物作为实体喷出。
 */
object AngelBlockBreakListener : Listener {

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockDamage(event: BlockDamageEvent) {
        val block = event.block
        val angel = BlockStorage.get(block) as? AngelBlockBlock ?: return
        val player = event.player
        if (player.gameMode != GameMode.SURVIVAL && player.gameMode != GameMode.CREATIVE) return

        event.isCancelled = true
        breakDirectly(angel, player)
    }

    /**
     * 兜底：创造模式或某些直接触发破坏流程的场景可能不经过 [BlockDamageEvent]，
     * 这里同样接管为瞬间破坏 + 直入背包。
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val block = event.block
        val angel = BlockStorage.get(block) as? AngelBlockBlock ?: return
        val player = event.player
        if (player.gameMode != GameMode.SURVIVAL && player.gameMode != GameMode.CREATIVE) return

        event.isCancelled = true
        breakDirectly(angel, player)
    }

    private fun breakDirectly(angel: AngelBlockBlock, player: Player) {
        val block = angel.block
        val world = block.world
        val oldData = block.blockData
        val center = block.location.add(0.5, 0.5, 0.5)

        // normallyDrops = false：不让 Rebar 生成掉落物实体，改由下面直接交给玩家。
        val broken = BlockStorage.breakBlock(block, BlockBreakContext.PluginBreak(block, normallyDrops = false))
            ?: return

        world.playSound(center, oldData.soundGroup.breakSound, SoundCategory.BLOCKS, 1.0f, 0.9f)
        world.spawnParticle(Particle.BLOCK, center, 18, 0.25, 0.25, 0.25, 0.0, oldData)

        if (player.gameMode == GameMode.CREATIVE) return

        val drop = dropStackOf(angel)
        val leftovers = player.inventory.addItem(drop)
        leftovers.values.forEach { over -> player.world.dropItem(player.location, over) }
    }

    private fun dropStackOf(angel: AngelBlockBlock): ItemStack =
        angel.defaultItem?.createNewItemStack() ?: ItemStack.of(Material.BLACK_WOOL)
}

package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.util.isChunkLoaded
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.event.block.TargetHitEvent
import org.bukkit.block.Block
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.BlockExplodeEvent
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockGrowEvent
import org.bukkit.event.block.BlockPhysicsEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.BlockSpreadEvent
import org.bukkit.event.block.FluidLevelChangeEvent
import org.bukkit.event.block.LeavesDecayEvent
import org.bukkit.event.block.NotePlayEvent
import org.bukkit.event.entity.EntityChangeBlockEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.util.UUID

/**
 * 红石模块事件监听器。
 *
 * 1. 标靶保护：三个红石方块以原版标靶（`Material.TARGET`）为物理载体，
 *    监听 [TargetHitEvent] 并取消，防止玩家用弹射物击打物理标靶改变 `power` / 安排衰减刻。
 * 2. 普通 BUD 触发：监听相邻方块的「变化」事件，通知被改变方块六个相邻位置上的 [BudBlock]。
 *    高级 BUD 不在此列（它自己每 tick 轮询方块实体数据）。
 *
 * 触发规则（对应 ExU `BlockBUD.onNeighborBlockChange`）：
 * - 只有普通 BUD 处于空闲（mode 0）时才响应；冷却 / 脉冲中忽略；
 * - 被改变方块本身是 BUD 类方块（普通或高级）时，不通知任何 BUD
 *   （原版 `par5 != this`，两类 BUD 共用同一方块类）；
 * - 作物生长（`BlockGrowEvent`）与骨粉催熟（`BlockFertilizeEvent`）不检测：
 *   既不作为触发源，也会抑制同一 tick 内因这些事件衍生出的 `BlockPhysicsEvent` 误触发。
 *
 * 优先级统一使用 `HIGHEST`：
 * - 低于 Rebar 的 `LOWEST` 权限 / 保护检查之后，`ignoreCancelled = true` 能看到保护取消结果；
 * - 高于 Rebar 的 `MONITOR`（它在 MONITOR 才把 BUD 从 `BlockStorage` 移除 / 放入），
 *   因此 BUD 类方块被破坏 / 爆炸时仍能识别其类型并被排除（放置则在 [onBlockPlace] 中按手持物品识别）。
 */
object RedstoneListener : Listener {

    private data class PosKey(val world: UUID, val x: Int, val y: Int, val z: Int)

    /** 单次清理阈值：超过后顺带移除过期的作物生长抑制记录。 */
    private const val MAX_SUPPRESSED = 512

    /** 本 tick 因作物生长 / 骨粉被排除的方块位置 → 记录时的 `world.gameTime`。 */
    private val growthSuppressed = HashMap<PosKey, Long>()

    fun initialize(plugin: Plugin) {
        // 支持重复初始化：先反注册旧的监听器，避免重复触发。
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    // ------------------------------------------------------------------
    // 标靶保护
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOWEST)
    fun onTargetHit(event: TargetHitEvent) {
        val block = event.hitBlock ?: return
        if (!block.isChunkLoaded) return
        val rebar = BlockStorage.get(block) ?: return
        if (isRedstoneTargetBlock(rebar)) {
            // 咱们的方块借用标靶的物理状态（power）保存输出等级，不允许弹射物击打覆盖或安排衰减刻。
            event.isCancelled = true
        }
    }

    // ------------------------------------------------------------------
    // 普通 BUD：方块变化事件
    // ------------------------------------------------------------------

    /** 方块状态变更（门 / 活板门 / 栅栏 / 红石火把 / 音符盒 / 比较器 / 红石线等的状态变化都会触发）。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPhysics(event: BlockPhysicsEvent) {
        val block = event.block
        if (isGrowthSuppressed(block)) return
        notifyChanged(block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val placed = event.blockPlaced
        // 放置 BUD 类方块本身不触发任何 BUD。Rebar 在 MONITOR 阶段才把新方块写入 BlockStorage，
        // 此处位于 HIGHEST，需要同时按手持物品的 Rebar key 判别放置的是不是 BUD。
        if (isBudItem(event.itemInHand) || isBudType(rebarBlockAt(placed))) return
        notifyChanged(placed)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        notifyChanged(event.block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPistonExtend(event: BlockPistonExtendEvent) {
        val direction = event.direction
        notifyChanged(event.block)
        notifyChanged(event.block.getRelative(direction))
        for (moved in event.blocks) {
            // 被推动方块的原位置与移动路径上的目标位置都发生了变化。
            notifyChanged(moved)
            notifyChanged(moved.getRelative(direction))
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockPistonRetract(event: BlockPistonRetractEvent) {
        val direction = event.direction
        val moveTo = direction.oppositeFace
        notifyChanged(event.block)
        notifyChanged(event.block.getRelative(direction))
        for (moved in event.blocks) {
            // 被拉动方块的原位置与拉回后的位置都发生了变化。
            notifyChanged(moved)
            notifyChanged(moved.getRelative(moveTo))
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntityChangeBlock(event: EntityChangeBlockEvent) {
        notifyChanged(event.block)
    }

    /** 蘑菇 / 火 / 草等扩散：被扩散方块位置与来源位置。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockSpread(event: BlockSpreadEvent) {
        notifyChanged(event.block)
        notifyChanged(event.source)
    }

    /** 石头被岩浆生成 / 雪生成 / 混凝土固化等「随机形成」（不含扩散，扩散见上）。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockForm(event: BlockFormEvent) {
        notifyChanged(event.block)
        notifyChanged(event.newState.block)
    }

    /** 雪融化 / 冰融化 / 珊瑚枯萎 / 火焰熄灭等。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockFade(event: BlockFadeEvent) {
        notifyChanged(event.block)
        notifyChanged(event.newState.block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBurn(event: BlockBurnEvent) {
        notifyChanged(event.block)
    }

    /** 流体 / 方块从一处移动到另一处（水 / 岩浆流动）。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockFromTo(event: BlockFromToEvent) {
        notifyChanged(event.block)
        notifyChanged(event.toBlock)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFluidLevelChange(event: FluidLevelChangeEvent) {
        notifyChanged(event.block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onLeavesDecay(event: LeavesDecayEvent) {
        notifyChanged(event.block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockExplode(event: BlockExplodeEvent) {
        notifyChanged(event.block)
        for (destroyed in event.blockList()) {
            notifyChanged(destroyed)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntityExplode(event: EntityExplodeEvent) {
        for (destroyed in event.blockList()) {
            notifyChanged(destroyed)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockDispense(event: BlockDispenseEvent) {
        notifyChanged(event.block)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onNotePlay(event: NotePlayEvent) {
        notifyChanged(event.block)
    }

    // ------------------------------------------------------------------
    // 作物生长 / 骨粉催熟：不检测，并抑制同 tick 衍生的物理事件
    // ------------------------------------------------------------------

    /**
     * 作物 / 植物自然生长（`BlockGrowEvent`）不触发普通 BUD。
     *
     * 不在此调用 [notifyChanged]；只记录位置，用于忽略同一 tick 内因该生长而引发的
     * [BlockPhysicsEvent]（若 26.3 服务端在生长时对作物调用 `notifyAndUpdatePhysics`）。
     * 注意 `BlockSpreadEvent` / `BlockFormEvent` 各自有独立的 HandlerList，不会进入本方法。
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockGrow(event: BlockGrowEvent) {
        suppressGrowth(event.block)
    }

    /** 骨粉催熟（`BlockFertilizeEvent`）不触发普通 BUD：记录被催熟的方块与所有结果方块位置。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockFertilize(event: BlockFertilizeEvent) {
        suppressGrowth(event.block)
        for (state in event.blocks) {
            suppressGrowth(state.block)
        }
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /**
     * 通知 [changed] 六个相邻位置上的普通 BUD（高级 BUD 走自身轮询，不在此列）。
     *
     * 若 [changed] 本身是 BUD 类方块（普通 / 高级），直接返回，不触发任何 BUD。
     */
    private fun notifyChanged(changed: Block) {
        if (!changed.isChunkLoaded) return
        if (isBudType(rebarBlockAt(changed))) return
        for (face in SIX_FACES) {
            val neighbor = changed.getRelative(face)
            if (!neighbor.isChunkLoaded) continue
            val bud = BlockStorage.get(neighbor) as? BudBlock ?: continue
            bud.tryTrigger()
        }
    }

    private fun isBudItem(stack: ItemStack?): Boolean =
        RebarItem.isRebarItem(stack, VmuKeys.BUD) || RebarItem.isRebarItem(stack, VmuKeys.BUD_ADVANCED)

    private fun Block.posKey(): PosKey = PosKey(world.uid, x, y, z)

    private fun suppressGrowth(block: Block) {
        if (!block.isChunkLoaded) return
        val now = block.world.gameTime
        if (growthSuppressed.size >= MAX_SUPPRESSED) {
            growthSuppressed.entries.removeIf { it.value < now }
        }
        growthSuppressed[block.posKey()] = now
    }

    private fun isGrowthSuppressed(block: Block): Boolean {
        if (growthSuppressed.isEmpty()) return false
        val key = block.posKey()
        val recorded = growthSuppressed[key] ?: return false
        if (recorded == block.world.gameTime) return true
        // 过期记录：当前 tick 再次命中时清理。
        growthSuppressed.remove(key)
        return false
    }
}

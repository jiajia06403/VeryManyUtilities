package io.github.verymanyutilities.item

import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import io.github.verymanyutilities.VmuConfig
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.block.AngelBlockBlock
import io.github.verymanyutilities.formatNumber
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.util.BoundingBox
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.floor

/**
 * 天使方块物品：右键时沿视线做体素射线，把方块放到准星尽头（最远 [VmuConfig.angelBlock] 格）。
 *
 * 原版「只能贴着已有方块放置」的限制来自放置流程，而不是方块本身；因此这里自己选目标格，
 * 再补发一次标准 [BlockPlaceEvent]，由 Rebar 的 `BlockListener` 完成真正的 Rebar 方块创建。
 * 这样保护插件（领地、冒险模式等）依旧能通过 `BlockPlaceEvent` 拦截。
 */
class AngelBlockItem(stack: ItemStack) : RebarItem(stack), InteractRebarItemHandler {

    companion object {
        /**
         * 同一玩家两次有效右键之间的最小间隔（纳秒）。
         *
         * 一次点击可能产生多个跨 tick 的事件：对着方块右键时服务端会补发 RIGHT_CLICK_AIR；
         * 按住右键时客户端每 4 tick（200ms）重发一次使用包。250ms 的窗口能覆盖这两类重复，
         * 又不会把正常连点误判成同一次点击。
         */
        private const val DEBOUNCE_NANOS = 250_000_000L

        /** 去重记录保留时长：超过后清理，避免离线玩家 UUID 无限累积。 */
        private const val RECORD_TTL_NANOS = 5_000_000_000L

        private val lastUseNanos = ConcurrentHashMap<UUID, Long>()
    }

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = VmuConfig.angelBlock
        return listOf(
            RebarArgument.of("reach", formatNumber(settings.reach)),
            RebarArgument.of("sneak_reach", formatNumber(settings.sneakReach)),
        )
    }

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        // 注意：PlayerInteractEvent 的 isCancelled() 等价于 useInteractedBlock() == DENY，
        // 右键空气时该值默认就是 DENY，不能用 isCancelled() 判断。这里只看物品使用是否被禁止。
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick ||
            event.useItemInHand() == Event.Result.DENY
        ) return

        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        // 无论最终能否放置，都不允许这次右键继续触发原版物品/方块交互。
        event.setUseItemInHand(Event.Result.DENY)
        event.setUseInteractedBlock(Event.Result.DENY)

        // 同一次点击可能触发多个事件（方块交互被拒后补发的右键空气、跨 tick 的重复使用包），
        // 按时间窗口去重，一次点击只放置一个方块。
        val now = System.nanoTime()
        val last = lastUseNanos[player.uniqueId]
        if (last != null && now - last < DEBOUNCE_NANOS) return
        if (lastUseNanos.size > 64 && Bukkit.getCurrentTick() % 100 == 0) {
            lastUseNanos.entries.removeIf { (_, lastUse) -> now - lastUse > RECORD_TTL_NANOS }
        }
        lastUseNanos[player.uniqueId] = now

        val held = player.inventory.getItem(EquipmentSlot.HAND) ?: return
        val settings = VmuConfig.angelBlock
        val maxDistance = if (player.isSneaking) settings.sneakReach else settings.reach

        val target = findTarget(player, maxDistance) ?: return
        if (isBlockedByEntity(player, target)) {
            player.sendActionBar(Component.translatable("verymanyutilities.message.angel_block.occupied"))
            return
        }

        val world = target.world
        if (!world.worldBorder.isInside(target.location)) {
            player.sendActionBar(Component.translatable("verymanyutilities.message.angel_block.blocked"))
            return
        }

        val oldState = target.blockData
        val replacedState = target.state
        target.setBlockData(Material.BLACK_WOOL.createBlockData(), false)

        @Suppress("DEPRECATION")
        val placeEvent = BlockPlaceEvent(
            target,
            replacedState,
            target.getRelative(org.bukkit.block.BlockFace.DOWN),
            held,
            player,
            true,
            EquipmentSlot.HAND,
        )
        val allowed = placeEvent.callEvent() && !placeEvent.isCancelled && placeEvent.canBuild()
        val placedBlock = BlockStorage.get(target)

        if (!allowed || placedBlock !is AngelBlockBlock) {
            // 事件被取消或 Rebar 未能创建方块时回滚，避免留下一个普通黑羊毛方块。
            if (BlockStorage.get(target) == null) {
                target.setBlockData(oldState, false)
            }
            if (!allowed) return
            player.sendActionBar(Component.translatable("verymanyutilities.message.angel_block.blocked"))
            return
        }

        if (player.gameMode != GameMode.CREATIVE) {
            val remaining = held.amount - 1
            if (remaining <= 0) {
                player.inventory.setItem(EquipmentSlot.HAND, null)
            } else {
                held.amount = remaining
                player.inventory.setItem(EquipmentSlot.HAND, held)
            }
        }

        val center = target.location.add(0.5, 0.5, 0.5)
        world.playSound(center, Material.BLACK_WOOL.createBlockData().soundGroup.placeSound, SoundCategory.BLOCKS, 1.0f, 0.85f)
        player.swingHand(EquipmentSlot.HAND)
    }

    /**
     * 沿视线做 DDA 体素遍历，返回射线上最后一个可替换格。
     *
     * 遇到第一个不可替换的实心方块就停下，所以贴着墙看时得到墙前那一格；
     * 看向空旷处时得到最远距离处的空气格。起点在玩家眼睛所在格，因此不存在「隔着墙凭空放」的情况。
     */
    private fun findTarget(player: Player, maxDistance: Double): Block? {
        val eye = player.eyeLocation
        val world = eye.world
        val direction = eye.direction.clone()
        if (direction.lengthSquared() < 1.0e-9) return null
        direction.normalize()

        var x = floor(eye.x).toInt()
        var y = floor(eye.y).toInt()
        var z = floor(eye.z).toInt()

        val stepX = when {
            direction.x > 1.0e-9 -> 1
            direction.x < -1.0e-9 -> -1
            else -> 0
        }
        val stepY = when {
            direction.y > 1.0e-9 -> 1
            direction.y < -1.0e-9 -> -1
            else -> 0
        }
        val stepZ = when {
            direction.z > 1.0e-9 -> 1
            direction.z < -1.0e-9 -> -1
            else -> 0
        }

        val tDeltaX = if (stepX != 0) abs(1.0 / direction.x) else Double.POSITIVE_INFINITY
        val tDeltaY = if (stepY != 0) abs(1.0 / direction.y) else Double.POSITIVE_INFINITY
        val tDeltaZ = if (stepZ != 0) abs(1.0 / direction.z) else Double.POSITIVE_INFINITY

        var tMaxX = when {
            stepX > 0 -> (x + 1.0 - eye.x) / direction.x
            stepX < 0 -> (eye.x - x) / -direction.x
            else -> Double.POSITIVE_INFINITY
        }
        var tMaxY = when {
            stepY > 0 -> (y + 1.0 - eye.y) / direction.y
            stepY < 0 -> (eye.y - y) / -direction.y
            else -> Double.POSITIVE_INFINITY
        }
        var tMaxZ = when {
            stepZ > 0 -> (z + 1.0 - eye.z) / direction.z
            stepZ < 0 -> (eye.z - z) / -direction.z
            else -> Double.POSITIVE_INFINITY
        }

        var lastX = Int.MIN_VALUE
        var lastY = 0
        var lastZ = 0
        var found = false
        var t = 0.0

        while (t <= maxDistance + 1.0e-7) {
            if (y !in world.minHeight until world.maxHeight) break
            if (!world.isChunkLoaded(x shr 4, z shr 4)) break

            val block = world.getBlockAt(x, y, z)
            if (block.isEmpty || block.isLiquid || block.isReplaceable) {
                lastX = x
                lastY = y
                lastZ = z
                found = true
            } else {
                break
            }

            val nextT = minOf(tMaxX, tMaxY, tMaxZ)
            if (nextT > maxDistance + 1.0e-7) break
            when {
                tMaxX <= tMaxY && tMaxX <= tMaxZ -> {
                    x += stepX
                    t = tMaxX
                    tMaxX += tDeltaX
                }
                tMaxY <= tMaxZ -> {
                    y += stepY
                    t = tMaxY
                    tMaxY += tDeltaY
                }
                else -> {
                    z += stepZ
                    t = tMaxZ
                    tMaxZ += tDeltaZ
                }
            }
        }

        if (!found) return null
        return world.getBlockAt(lastX, lastY, lastZ)
    }

    /** 目标格不能与玩家或其它存活实体的碰撞箱重叠（与原版放置实体碰撞规则一致）。 */
    private fun isBlockedByEntity(player: Player, target: Block): Boolean {
        val box = BoundingBox(
            target.x.toDouble(), target.y.toDouble(), target.z.toDouble(),
            target.x + 1.0, target.y + 1.0, target.z + 1.0,
        )
        if (player.boundingBox.overlaps(box)) return true

        val center = target.location.add(0.5, 0.5, 0.5)
        return target.world.getNearbyEntities(center, 1.5, 1.5, 1.5).any { entity ->
            if (entity === player || entity !is LivingEntity || entity.isDead) return@any false
            if (entity is Player && entity.gameMode == GameMode.SPECTATOR) return@any false
            entity.boundingBox.overlaps(box)
        }
    }
}

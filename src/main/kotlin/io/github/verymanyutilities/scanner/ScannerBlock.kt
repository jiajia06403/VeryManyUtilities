package io.github.verymanyutilities.scanner

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VmuKeys
import net.kyori.adventure.text.Component
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.type.Observer
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import kotlin.math.abs

/**
 * 扫描仪（移植 ExU2 `BlockAdvInteractor.Scanner` / `TileScanner`，按用户修改后的规则实现）。
 *
 * 规则：正面相邻方块 == 设定的目标方块 → 向背面输出 15 级红石信号；否则（或未设定目标）不输出。
 * 潜行 + 右键正面并手持方块可设定目标（不消耗物品、不放置方块）；潜行 + 空手右键正面清除目标。
 *
 * ## 物理载体：原版观察者（`Material.OBSERVER`）
 *
 * 扫描仪以原版观察者方块作为物理载体，并把观察者的 `FACING` 设为**正面**（被扫描的一侧）：
 * - 观察者的 `getSignal` / `getDirectSignal` 只在 `direction == FACING` 时返回 15（26.3 `ObserverBlock` 字节码），
 *   而 `Level.getBestNeighborSignal` 查询接收者 R 时传入的是「R → 发射者」方向，因此只有位于
 *   `FACING.getOpposite()`（背面）的邻居能读到 15；其余五个方向（含正面与四个侧面）恒为 0，
 *   红石线也只会在背面连接。这天然就是**只向背面**输出，背面方块同时被强充能（与原版中继器一致）。
 * - 观察者自带 `POWERED` 状态：为 true 时背面纹理亮起并输出 15，为 false 时无输出。
 *
 * ## 输出控制：直接写 `POWERED` + 拦截原版自动脉冲
 *
 * 观察者自身有一套「正面邻居变化 → 2 游戏刻后自动脉冲」的原版逻辑，会与我们控制的输出冲突：
 * - 正面邻居变化时 `ObserverBlock.updateShape` 只会安排一次计划刻，不会立即改状态；
 * - 计划刻执行 `ObserverBlock.tick` 时，会先调用 Paper 的
 *   `CraftEventFactory.callBinaryRedstoneChange`（触发 [org.bukkit.event.block.BlockRedstoneEvent]），
 *   只有事件最终的 `newCurrent` 仍等于「原版想切到的状态」才会真正改写 `POWERED`。
 * 因此 [ScannerListener] 对扫描仪方块收到的 [org.bukkit.event.block.BlockRedstoneEvent] 把 `newCurrent`
 * 改回当前实际输出等级，原版 `tick` 就会提前返回，既不翻转状态也不发送邻居更新：
 * - 未输出时正面邻居变化产生的自动脉冲被拦下（不会误输出）；
 * - 已输出时原版想熄灭的尝试同样被拦下（输出保持到我们主动关闭为止）。
 *
 * 我们自己的写入（`block.blockData = data`，`applyPhysics = true`）只改方块状态、不经过
 * `ObserverBlock.tick`，不会触发上述事件，但会正常通知邻居（红石线等）重新计算，因此输出实时生效。
 *
 * 输出状态由 [tick] 每游戏刻按「正面方块类型 == 目标」重新判定并同步（状态未变时不写方块数据，
 * 不产生任何物理更新）；设定 / 清除目标时立即同步一次。目标持久化在方块 PDC 的
 * [VmuKeys.SCANNER_TARGET]（方块 key 字符串，如 `minecraft:stone`）；朝向持久化在观察者方块状态里。
 *
 * ## 朝向约定
 *
 * 放置后**正面（检测面）朝向玩家**：正面 = 放置时点击的方块面（点击地面顶面 → 正面朝上），
 * 因此玩家放下后可以直接看到并右键正面；背面（输出面）朝向放置时点击的那个方块。
 * 玩家无法直接右键被方块挡住的面，所以正面必须朝玩家而不是朝被点击的方块。
 */
class ScannerBlock : RebarBlock, TickingRebarBlock, InteractRebarBlockHandler {

    /** 正面（被扫描的一侧）：物理观察者的 `FACING`（检测面）；背面 = `front.oppositeFace`（输出面）。 */
    internal var front: BlockFace = BlockFace.NORTH
        private set

    /** 当前设定的目标方块 key（如 `minecraft:stone`）；`null` 表示未设定。 */
    internal var target: String? = null
        private set

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        setTickInterval(1)
        front = inferFront(context)
        target = null
        refresh()
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        setTickInterval(1)
        front = (block.blockData as? Observer)?.facing?.takeIf { it.isCartesian } ?: BlockFace.NORTH
        target = pdc.get(VmuKeys.SCANNER_TARGET, PersistentDataType.STRING)?.takeIf { it.isNotEmpty() }
    }

    /**
     * 区块加载完成：从物理观察者方块重新读取朝向（以方块状态为准），
     * 并按持久化的目标重新同步一次物理输出（修正卸载期间的偏差）。
     */
    override fun postLoad() {
        (block.blockData as? Observer)?.facing?.takeIf { it.isCartesian }?.let { front = it }
        refresh()
    }

    override fun write(pdc: PersistentDataContainer) {
        val current = target ?: return
        pdc.set(VmuKeys.SCANNER_TARGET, PersistentDataType.STRING, current)
    }

    override fun tick() {
        refresh()
    }

    /** 当前物理输出等级（15 = 已输出，0 = 未输出），供 [ScannerListener] 固定观察者状态。 */
    internal val currentPower: Int
        get() = if ((block.blockData as? Observer)?.isPowered == true) MAX_POWER else 0

    /**
     * 按「正面相邻方块是否为目标方块」同步观察者的 `POWERED`（以及 `FACING`，防止被外部改写）。
     * 状态已经一致时不写方块数据，避免无意义的物理更新与事件。
     */
    internal fun refresh() {
        val data = block.blockData as? Observer ?: return
        val desired = desiredOutput() ?: return
        val facingChanged = data.facing != front
        if (!facingChanged && data.isPowered == desired) return
        if (facingChanged) data.facing = front
        data.isPowered = desired
        block.blockData = data
    }

    /**
     * 期望的输出状态：目标已设定且正面相邻方块类型与目标一致 → true。
     * 正面位于未加载区块时返回 `null`（保持现状，等区块加载后的 tick 再判定）。
     */
    private fun desiredOutput(): Boolean? {
        val wanted = target ?: return false
        val face = front
        val fx = block.x + face.modX
        val fy = block.y + face.modY
        val fz = block.z + face.modZ
        val world = block.world
        if (!world.isChunkLoaded(fx shr 4, fz shr 4)) return null
        return world.getBlockAt(fx, fy, fz).type.key.toString() == wanted
    }

    // ------------------------------------------------------------------
    // 交互
    // ------------------------------------------------------------------

    /**
     * 交互规则（仅主手、仅右键方块）：
     * - 潜行 + 右键**正面** + 手持方块：把目标设为该方块（不消耗物品、不放置方块，创造 / 生存一致）；
     * - 潜行 + 右键**正面** + 空手：清除目标；
     * - 潜行 + 右键**正面** + 非方块物品：不修改目标，动作栏提示需要手持方块；
     * - 潜行 + 右键其他面：不拦截，交给原版（例如在扫描仪侧面 / 背面放方块）；
     * - 非潜行空手右键：仅在动作栏显示当前目标，不拦截任何原版行为（观察者本身没有右键交互）。
     */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND) return
        if (event.action != Action.RIGHT_CLICK_BLOCK) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        val held = event.item?.takeUnless { it.isEmpty || it.type.isAir }

        if (!player.isSneaking) {
            if (held == null) {
                val current = target
                player.sendActionBar(
                    if (current == null) {
                        message(player, "current_none")
                    } else {
                        message(player, "current", RebarArgument.of("target", targetName(current)))
                    }
                )
            }
            return
        }

        if (event.blockFace != front) return

        // 关闭方块与物品交互：既不放置手持方块，也不消耗物品 / 触发物品使用。
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)

        if (held == null) {
            target = null
            refresh()
            player.sendActionBar(message(player, "cleared"))
        } else {
            val key = targetKeyFor(held.type)
            if (key == null) {
                player.sendActionBar(message(player, "not_block"))
            } else {
                target = key
                refresh()
                player.sendActionBar(message(player, "set", RebarArgument.of("target", targetName(key))))
            }
        }
        player.swingHand(EquipmentSlot.HAND)
    }

    /** 手持物品对应的「被放置方块」key；非方块物品返回 `null`。 */
    private fun targetKeyFor(material: Material): String? {
        material.asBlockType()?.let { return it.key.toString() }
        return BLOCK_ITEM_ALIASES[material]?.key?.toString()
    }

    /** 目标方块 key 的本地化名称组件（按玩家语言渲染）；未知 key 回退为原始字符串。 */
    private fun targetName(key: String): Component {
        val blockType = NamespacedKey.fromString(key)?.let { Registry.BLOCK.get(it) }
        return if (blockType != null) Component.translatable(blockType) else Component.text(key)
    }

    private fun message(player: Player, key: String, vararg args: RebarArgument): Component =
        GlobalTranslator.render(Component.translatable(MESSAGE_PREFIX + key, *args), player.locale())

    // ------------------------------------------------------------------
    // 朝向推断
    // ------------------------------------------------------------------

    /**
     * 正面（朝向玩家的一面）：
     * - 玩家放置：取被点击方块面，即放置位置相对被点击方块的方向（点击地面顶面 → 正面 UP；
     *   点击墙面 → 正面朝向玩家、背面贴着墙）；若替换了可替换方块导致两者同坐标，
     *   退回玩家视线方向的反方向；
     * - 非玩家生成（命令 / 插件）：使用上下文给出的朝向，默认 NORTH。
     */
    private fun inferFront(context: BlockCreateContext): BlockFace {
        val place = context as? BlockCreateContext.PlayerPlace
        if (place == null) {
            return context.facingVertical.takeIf { it.isCartesian } ?: BlockFace.NORTH
        }
        val event = place.event
        val against = event.blockAgainst
        val placed = event.blockPlaced
        when {
            placed.x - against.x == 1 -> return BlockFace.EAST
            placed.x - against.x == -1 -> return BlockFace.WEST
            placed.y - against.y == 1 -> return BlockFace.UP
            placed.y - against.y == -1 -> return BlockFace.DOWN
            placed.z - against.z == 1 -> return BlockFace.SOUTH
            placed.z - against.z == -1 -> return BlockFace.NORTH
        }
        return lookDirection(place.player)?.oppositeFace ?: BlockFace.NORTH
    }

    /** 玩家视线最接近的坐标轴方向。 */
    private fun lookDirection(player: Player): BlockFace? {
        val dir = player.location.direction
        val ax = abs(dir.x)
        val ay = abs(dir.y)
        val az = abs(dir.z)
        if (ax == 0.0 && ay == 0.0 && az == 0.0) return null
        return when {
            ay >= ax && ay >= az -> if (dir.y > 0) BlockFace.UP else BlockFace.DOWN
            ax >= az -> if (dir.x > 0) BlockFace.EAST else BlockFace.WEST
            else -> if (dir.z > 0) BlockFace.SOUTH else BlockFace.NORTH
        }
    }

    internal companion object {
        /** 观察者 POWERED 时的满额红石输出等级。 */
        const val MAX_POWER = 15

        private const val MESSAGE_PREFIX = "verymanyutilities.message.scanner."

        /**
         * 物品 ID 与方块 ID 不一致的常见「方块物品」：红石粉放置的是红石线，线放置的是绊线。
         * 其余方块物品的 `Material.asBlockType()` 即为其被放置的方块类型。
         */
        private val BLOCK_ITEM_ALIASES: Map<Material, Material> = mapOf(
            Material.REDSTONE to Material.REDSTONE_WIRE,
            Material.STRING to Material.TRIPWIRE,
        )
    }
}

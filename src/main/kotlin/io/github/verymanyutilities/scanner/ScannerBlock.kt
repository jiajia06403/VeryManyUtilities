package io.github.verymanyutilities.scanner

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.block.interfaces.TickingRebarBlock
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.redstone.TARGET_MAX_POWER
import io.github.verymanyutilities.redstone.setTargetPower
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

/**
 * 扫描仪（移植 ExU2 `BlockAdvInteractor.Scanner` / `TileScanner`，按用户修改后的规则实现）。
 *
 * 规则：正面相邻方块 == 设定的目标方块 → **向六个方向**输出 15 级红石信号；否则（或未设定目标）不输出。
 * 潜行 + 右键正面并手持方块可设定目标（不消耗物品、不放置方块）；潜行 + 空手右键正面清除目标。
 *
 * ## 物理载体：原版标靶（`Material.TARGET`）
 *
 * 与 BUD / 红石钟 / TPS 计量器一致，扫描仪借用原版标靶作为物理载体：
 * - 26.3 中标靶的 `getSignal` 与方向无关，直接返回 `power`，因此把 `power` 写为 0 / 15
 *   （[setTargetPower]）即可对六个方向同时发射对应等级的弱充能（本插件的六面输出需求）。
 * - 标靶自带 `power`（0–15）且不会被邻居更新 / 随机刻重置；弹射物击打会改写 `power`，
 *   由 `RedstoneListener` 的 `TargetHitEvent` 拦截（[io.github.verymanyutilities.redstone.isRedstoneTargetBlock]
 *   已把扫描仪列入保护名单）。
 * - 朝向不再由载体方块状态承载（标靶没有 `facing` 属性），持久化在方块 PDC 的
 *   [VmuKeys.SCANNER_FACING]；资源包外观属性通过 [getBlockTextureProperties] 暴露
 *   `facing=<up/down/north/south/east/west>`（取值数虚报为 20，压过标靶 `power` 的 16 种取值，
 *   保证 `facing` 排在 CMD index 1——资源包选择器固定在该索引）。
 *
 * ## 输出控制
 *
 * 输出状态由 [tick] 每游戏刻按「正面方块类型 == 目标」重新判定并同步（状态未变时不写方块数据，
 * 不产生任何物理更新）；设定 / 清除目标时立即同步一次。目标持久化在方块 PDC 的
 * [VmuKeys.SCANNER_TARGET]（方块 key 字符串，如 `minecraft:stone`）。
 *
 * ## 朝向约定（与原版侦测器一致）
 *
 * 放置后**正面（红色"脸"，检测面）朝向玩家视线方向**（即背离玩家、指向放置时看向的方块，
 * 与原版侦测器 16w41a 起「侦测面朝向玩家视线方向、输出端朝向玩家」的放置规则一致）：
 * 正面 = 玩家视线最接近的坐标轴方向（含上下），因此红色面贴着 / 指向被扫描的方块，
 * 背面（红石点纹理）朝向玩家。
 *
 * 旧版本扫描仪以原版观察者为载体，区块加载时在 [postLoad] 归一化为标靶（朝向从旧观察者的
 * `FACING` 迁移，模型旋转关系不变，外观无缝过渡）。
 */
class ScannerBlock : RebarBlock, TickingRebarBlock, InteractRebarBlockHandler {

    /** 正面（被扫描的一侧，红色"脸"纹理所在面）；背面 = `front.oppositeFace`。 */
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
        front = pdc.get(VmuKeys.SCANNER_FACING, PersistentDataType.STRING)
            ?.let { parseFacing(it) }
            ?: (block.blockData as? Observer)?.facing?.takeIf { it.isCartesian }
            ?: BlockFace.NORTH
        target = pdc.get(VmuKeys.SCANNER_TARGET, PersistentDataType.STRING)?.takeIf { it.isNotEmpty() }
    }

    /**
     * 区块加载完成：
     * - 旧数据（物理载体还是原版观察者）读取观察者朝向后把载体归一化为标靶；
     * - 按持久化的目标重新同步一次物理输出（修正卸载期间的偏差）。
     */
    override fun postLoad() {
        val oldObserver = block.blockData as? Observer
        if (oldObserver != null) {
            // 旧版本扫描仪的物理载体是观察者：朝向已在构造时迁出，这里仅归一化载体材质。
            block.setType(Material.TARGET, false)
        }
        refresh()
    }

    override fun write(pdc: PersistentDataContainer) {
        pdc.set(VmuKeys.SCANNER_FACING, PersistentDataType.STRING, front.name)
        val current = target
        if (current != null) {
            pdc.set(VmuKeys.SCANNER_TARGET, PersistentDataType.STRING, current)
        } else {
            pdc.remove(VmuKeys.SCANNER_TARGET)
        }
    }

    override fun tick() {
        refresh()
    }

    /**
     * 按「正面相邻方块是否为目标方块」同步物理标靶的 `power`（0 / 15，六面输出）。
     * 状态已经一致时不写方块数据，避免无意义的物理更新。
     */
    internal fun refresh() {
        val desired = desiredOutput() ?: return
        block.setTargetPower(if (desired) TARGET_MAX_POWER else 0)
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
     * - 非潜行空手右键：仅在动作栏显示当前目标，不拦截任何原版行为（标靶本身没有右键交互）。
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
    // 朝向推断与资源包属性
    // ------------------------------------------------------------------

    /**
     * 向资源包暴露外观朝向：`facing=up/down/north/south/east/west`（红色"脸"所在面）。
     *
     * 取值数虚报为 20：CMD 属性按可能取值数降序排列，标靶载体自带的 `power` 有 16 种取值，
     * 虚报的 20 保证 `facing` 恒占 CMD index 1（资源包扫描仪选择器固定监听该索引）。
     * 朝向仅放置时确定，之后不变，无需主动刷新贴图实体。
     */
    override fun getBlockTextureProperties(): MutableMap<String, Pair<String, Int>> {
        val properties = super.getBlockTextureProperties()
        properties["facing"] = front.name.lowercase() to FACING_TEXTURE_VALUE_COUNT
        return properties
    }

    /**
     * 正面（红色"脸"，检测面）：与原版侦测器的放置规则一致——
     * 正面朝向玩家视线最接近的坐标轴方向（含上下），即背离玩家、指向放置时看向的方块，
     * 输出面（背面，红石点纹理）朝向玩家。非玩家生成（命令 / 插件）使用上下文给出的朝向，默认 NORTH。
     */
    private fun inferFront(context: BlockCreateContext): BlockFace {
        return context.facingVertical.takeIf { it.isCartesian } ?: BlockFace.NORTH
    }

    /** 解析 PDC 中保存的 BlockFace 枚举名；无效或非正交方向返回 `null`。 */
    private fun parseFacing(name: String): BlockFace? =
        runCatching { BlockFace.valueOf(name) }.getOrNull()?.takeIf { it.isCartesian }

    internal companion object {
        /** 标靶 `power` 的满额红石输出等级。 */
        const val MAX_POWER = TARGET_MAX_POWER

        /**
         * 资源包 `facing` 属性虚报的取值数：需大于标靶 `power` 的 16 种取值，
         * 保证按取值数降序排列时 `facing` 排在 CMD index 1。
         */
        const val FACING_TEXTURE_VALUE_COUNT = 20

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

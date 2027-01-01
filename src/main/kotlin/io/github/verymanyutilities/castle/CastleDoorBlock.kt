package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.waila.WailaDisplay
import io.github.verymanyutilities.VmuKeys
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.data.BlockData
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 城堡门（暮色森林 Castle Door 的服务端复刻）。
 *
 * 状态机与暮色森林 `CastleDoorBlock` 一致：
 * - [active]：已激活，等待下一次状态切换（[transitionAt] 时刻）；
 * - [vanished]：已暂时消失，物理方块为结构空位，但 Rebar 方块数据仍保留在原位，
 *   因此该位置依然被占用；消失期间原地保留一个 0.125 倍大小的黄绿色染色玻璃展示实体，
 *   到时间后恢复为原方块并移除展示实体；
 * - 状态与切换时刻写入 Rebar 方块 PDC，展示实体通过 [EntityHolderRebarBlock] 持久化，
 *   区块卸载 / 服务器重启后仍能恢复；
 * - 填入的方块材质由 [fillMaterial] 持久化：可见时物理方块直接切换为该完整方块，
 *   空框架则显示 [CastleDoorVariants.FRAME_MATERIAL]。
 *
 * 客户端外观（资源包）：通过 [getBlockTextureProperties] 暴露 `overlay` 自定义贴图属性，
 * 资源包据此在载体方块（铁块或填充方块）表面叠加一层中央「同心方块」图案：
 * - `overlay=red`：静止的框架 / 填充门（红色同心方块，参考暮色森林消失方块中心图案）；
 * - `overlay=lime`：已激活（含相邻连锁激活），图案变为黄绿色（暮色森林消失方块色）；
 * - `overlay=none`：完全消失期间，不渲染任何图案（物理方块为结构空位）。
 * `overlay` 声明的可能取值数为 [OVERLAY_TEXTURE_VARIANTS]（100）：贴图属性按可能取值数
 * 降序排序，声明 100 可保证它恒占 custom_model_data index 1，不会被原版载体方块
 * 状态属性（如朝向、轴向等）挤到其他下标。状态变化时调用 [refreshBlockTextureItem]
 * 刷新展示实体的物品组件；未安装资源包时该属性无效果，仍显示原版载体方块。
 *
 * 具体调度与相邻传播由 [CastleDoorManager] 统一处理。
 */
class CastleDoorBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context), InteractRebarBlockHandler, EntityHolderRebarBlock {

    /** 填入的完整方块；null 表示空框架。 */
    internal var fillMaterial: Material? = CastleDoorVariants.fillOf(context.item)

    /** 按放置时的方向保存的填充方块状态（BlockData 字符串）；无朝向或不适用时为 null。 */
    internal var fillState: String? = CastleDoorVariants.placementState(fillMaterial, context)

    /** 可见时的物理方块材质。 */
    internal val visibleMaterial: Material
        get() = fillMaterial ?: CastleDoorVariants.FRAME_MATERIAL

    /** 可见时应使用的方块状态：优先采用放置时保存的朝向，否则用默认状态。 */
    internal fun visibleBlockData(): BlockData {
        val material = visibleMaterial
        val stored = fillState?.let { state ->
            runCatching { Bukkit.createBlockData(state) }.getOrNull()
        }
        return if (stored != null && stored.material == material) stored else material.createBlockData()
    }

    /** 对应暮色森林的 `active` 状态。 */
    internal var active: Boolean = false

    /** 对应暮色森林的 `vanished` 状态。 */
    internal var vanished: Boolean = false

    /**
     * 向资源包暴露当前外观状态（见类注释）：静止=red，已激活=lime，消失=none。
     * second 为声明的可能取值数（[OVERLAY_TEXTURE_VARIANTS]），用于压过载体方块
     * 原版状态属性、保证 `overlay` 恒占 custom_model_data index 1。
     */
    override fun getBlockTextureProperties(): MutableMap<String, Pair<String, Int>> {
        val properties = super.getBlockTextureProperties()
        properties[OVERLAY_TEXTURE_PROPERTY] = overlayTextureValue() to OVERLAY_TEXTURE_VARIANTS
        return properties
    }

    /** 当前外观对应的 `overlay` 贴图属性值。 */
    private fun overlayTextureValue(): String = when {
        vanished -> OVERLAY_TEXTURE_NONE
        active -> OVERLAY_TEXTURE_LIME
        else -> OVERLAY_TEXTURE_RED
    }

    /**
     * 下一次状态切换的世界刻（`world.gameTime`，世界总游戏刻）；-1 表示当前没有待处理的切换。
     *
     * 不能用 `world.fullTime`：Paper 26.3 中它返回维度默认时钟（昼夜时钟）的时间，
     * `doDaylightCycle=false` 或时钟暂停时会冻结，导致门永远等不到切换时刻。
     */
    internal var transitionAt: Long = -1L

    /** 上一 tick 是否检测到红石信号，用于只在信号上升沿触发。 */
    internal var wasPowered: Boolean = false

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    ) {
        fillMaterial = pdc.get(VmuKeys.CASTLE_DOOR_FILL, PersistentDataType.STRING)
            ?.let { Material.matchMaterial(it) }
            ?.takeIf { it in CastleDoorVariants.FULL_CUBE_MATERIALS }
        fillState = pdc.get(CastleDoorVariants.FILL_STATE_KEY, PersistentDataType.STRING)
        active = pdc.get(VmuKeys.CASTLE_DOOR_ACTIVE, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: false
        vanished = pdc.get(VmuKeys.CASTLE_DOOR_VANISHED, PersistentDataType.BYTE)?.let { it.toInt() != 0 } ?: false
        transitionAt = pdc.get(VmuKeys.CASTLE_DOOR_TRANSITION, PersistentDataType.LONG) ?: -1L
    }

    override fun write(pdc: PersistentDataContainer) {
        val fill = fillMaterial
        if (fill == null) {
            pdc.remove(VmuKeys.CASTLE_DOOR_FILL)
            pdc.remove(CastleDoorVariants.FILL_STATE_KEY)
        } else {
            pdc.set(VmuKeys.CASTLE_DOOR_FILL, PersistentDataType.STRING, fill.name)
        }
        fillState?.let { pdc.set(CastleDoorVariants.FILL_STATE_KEY, PersistentDataType.STRING, it) }
        pdc.set(VmuKeys.CASTLE_DOOR_ACTIVE, PersistentDataType.BYTE, if (active) 1 else 0)
        pdc.set(VmuKeys.CASTLE_DOOR_VANISHED, PersistentDataType.BYTE, if (vanished) 1 else 0)
        pdc.set(VmuKeys.CASTLE_DOOR_TRANSITION, PersistentDataType.LONG, transitionAt)
    }

    /**
     * 区块加载完成后按状态补齐 / 清理消失标记展示实体。
     * 展示实体本身会随区块一起保存，这里只处理被外部移除或状态不一致的情况。
     */
    override fun postLoad() {
        if (vanished) {
            showVanishedMarker()
        } else {
            hideVanishedMarker()
        }
    }

    /** 消失期间显示：原位置一个黄绿色染色玻璃的展示实体，缩放为 0.125 倍。 */
    internal fun showVanishedMarker() {
        if (!isChunkLoaded) return
        if (getHeldEntityUuid(MARKER_ENTITY) != null) return

        val transform = TransformBuilder().scale(MARKER_SCALE, MARKER_SCALE, MARKER_SCALE)
        val display = BlockDisplayBuilder()
            .blockData(Material.LIME_STAINED_GLASS.createBlockData())
            .transformation(transform)
            .viewRange(1.0f)
            .persistent(true)
            .build(block.location.toCenterLocation())

        // 仅作占位标记：不受重力、不发声、不可被伤害。
        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)

        addEntity(MARKER_ENTITY, display)
    }

    internal fun hideVanishedMarker() {
        tryRemoveEntity(MARKER_ENTITY)
    }

    /**
     * 右键触发：与暮色森林 `CastleDoorBlock#useWithoutItem` 一致，**仅空手右键**触发开门。
     *
     * 暮色森林只覆写 `useWithoutItem`，手持任意物品时走原版 `useItemOn`（放置方块 / 使用物品），
     * 因此无需潜行即可在门上建造；消失中或已激活时再次右键无效。
     */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (!event.action.isRightClick) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        // 仅处理主手：避免主手持物品、副手空手时副手事件触发开门。
        if (event.hand != EquipmentSlot.HAND) return
        // 主手持有物品时不触发、不拦截，交给原版放置 / 使用流程。
        if (event.item?.isEmpty == false) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        event.setUseInteractedBlock(Event.Result.DENY)
        if (CastleDoorManager.tryActivate(this)) {
            player.swingHand(EquipmentSlot.HAND)
        }
    }

    /** 破坏 / 中键拾取时按当前填充重建物品。 */
    override fun getDropItem(context: BlockBreakContext): ItemStack? =
        CastleDoorVariants.stack(fillMaterial) ?: super.getDropItem(context)

    override fun getPickItem(player: Player, includeData: Boolean): ItemStack? =
        CastleDoorVariants.stack(fillMaterial) ?: super.getPickItem(player, includeData)

    override fun getWaila(player: Player): WailaDisplay? =
        WailaDisplay.of(
            this,
            player,
            GlobalTranslator.render(CastleDoorVariants.displayName(fillMaterial), player.locale()),
        )

    companion object {
        /** 消失标记展示实体在 [EntityHolderRebarBlock] 中的名字。 */
        private const val MARKER_ENTITY = "vanish_marker"

        /** 消失标记的缩放比例。 */
        private const val MARKER_SCALE = 0.125

        /** 资源包外观属性名（custom_model_data nested select index 1）。 */
        const val OVERLAY_TEXTURE_PROPERTY = "overlay"

        /** [OVERLAY_TEXTURE_PROPERTY]：静止框架 / 填充门（红色同心方块图案）。 */
        const val OVERLAY_TEXTURE_RED = "red"

        /** [OVERLAY_TEXTURE_PROPERTY]：已激活（黄绿色同心方块图案）。 */
        const val OVERLAY_TEXTURE_LIME = "lime"

        /** [OVERLAY_TEXTURE_PROPERTY]：完全消失期间（不渲染图案）。 */
        const val OVERLAY_TEXTURE_NONE = "none"

        /**
         * [OVERLAY_TEXTURE_PROPERTY] 的声明可能取值数。
         *
         * 实际取值只有 red / lime / none 三种，但贴图属性按「可能取值数降序」排序后
         * 依次占据 custom_model_data index 1、2…；载体方块是任意完整方块，其原版状态
         * 属性（朝向、轴向等）取值数不定，声明 100（参考 RedstoneClockBlock 的做法）
         * 可保证 overlay 恒排 index 1。
         */
        const val OVERLAY_TEXTURE_VARIANTS = 100
    }
}

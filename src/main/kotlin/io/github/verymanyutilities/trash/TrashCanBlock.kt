package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.CargoRebarBlock
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.block.interfaces.InteractRebarBlockHandler
import io.github.pylonmc.rebar.block.interfaces.VirtualInventoryRebarBlock
import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.logistics.LogisticGroup
import io.github.pylonmc.rebar.logistics.LogisticGroupType
import io.github.pylonmc.rebar.logistics.slot.LogisticSlot
import io.github.pylonmc.rebar.util.IMMEDIATE_FACES
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.util.ResourcePackFallbackHolder
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer
import xyz.xenondevs.invui.inventory.VirtualInventory
import xyz.xenondevs.invui.inventory.event.UpdateReason

/**
 * 垃圾桶方块：
 * - 实现 [CargoRebarBlock]，六个面都暴露名为 `input` 的输入物流组，
 *   任何送入该组的物品都会被 [TrashLogisticSlot] 立即吞掉，因此可接入 Pylon 的货运管道
 *   （CargoDuct）以及其它直接相邻的货运方块。
 * - 还实现 [VirtualInventoryRebarBlock]，额外暴露一个 1 格标准虚拟库存，兼容只认
 *   `VirtualInventoryRebarBlock` 的搬运实现（物品写进去后下一 tick 清空）。
 * - 实现 [InteractRebarBlockHandler]，玩家手持物品右键时销毁主手的整组物品。
 *
 * 外观：物理载体为屏障（[TrashCan.CARRIER]），可见外观分两套互斥呈现——
 * 使用资源包自定义方块贴图的玩家看到资源包的 ExU2 三段桶形模型；其余玩家看到
 * [TrashCanDisplays] 的原版材质回退展示实体（桶身 + 桶沿 + 提手），可见性由
 * [io.github.verymanyutilities.util.ResourcePackFallbacks] 逐玩家切换。
 *
 * Rebar 生命周期说明（对照 `CargoRebarBlock` / `LogisticRebarBlock` 与 `BlockStorage`）：
 * - 放置流程：create 构造 → 写入 BlockStorage → `RebarBlockPlaceEvent`
 *   （`CargoRebarBlock.onPlace` 在 HIGH 优先级连接相邻货运方块/管道）→ `postInitialise()`。
 *   因此货运面配置 (`addCargoLogisticGroup` / `cargoTransferRate`) 必须在 **create 构造** 中完成，
 *   这样 `onPlace` 连接时 `cargoLogisticGroups` 已就绪；而物流组只需在 `postInitialise()` 中创建即可，
 *   货运转运 ticker 首次运行前 `input` 组已存在。
 * - 读取流程：load 构造 → `RebarBlockDeserializeEvent`（`CargoRebarBlock` 自动从 PDC 恢复货运面配置与速率）
 *   → `postInitialise()`（重建 `input` 物流组）→ 初始化事件 → `postLoad()` → `RebarBlockLoadEvent`
 *   （`CargoRebarBlock.onLoad` 重新启动 ticker）。
 *   注意 `LogisticRebarBlock` 的物流组不写入 PDC，每次加载都要重新创建，所以不能放在 load 构造里，
 *   而是放在同时覆盖放置与加载两种路径的 `postInitialise()` 中。
 */
class TrashCanBlock : RebarBlock, CargoRebarBlock, VirtualInventoryRebarBlock, InteractRebarBlockHandler,
    EntityHolderRebarBlock, ResourcePackFallbackHolder {

    /**
     * 给只认 [VirtualInventoryRebarBlock] 的搬运实现用的标准 1 格库存。
     *
     * 不能直接用 [TrashLogisticSlot] 顶替：那些实现写 Inventory 后会回读数量判断成功，
     * 而 `TrashLogisticSlot.set` 是 no-op，回读永远是空。所以这里放一个真的虚拟库存，
     * 写入成功后留到下一 tick 再清空。物流组那条路仍然即时销毁。
     */
    private val compatInventory = VirtualInventory(1)
    private var compatClearScheduled = false

    init {
        compatInventory.addPostUpdateHandler { event ->
            if (event.newItem != null) scheduleCompatClear()
        }
    }

    /** 创造构造函数：在 `RebarBlockPlaceEvent` 之前登记所有货运面与转运速率。 */
    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        for (face in IMMEDIATE_FACES) {
            addCargoLogisticGroup(face, INPUT_GROUP)
        }
        cargoTransferRate = CARGO_TRANSFER_RATE
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
    }

    /** 加载构造函数：货运面配置由 [CargoRebarBlock] 在反序列化事件中从 PDC 恢复。 */
    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        // 旧版本垃圾桶的物理载体是铁块，先归一化为屏障，再补齐回退展示实体并切换可见性。
        TrashCanDisplays.normalizeCarrier(this)
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
        applyFallbackVisibility()
    }

    override fun fallbackDisplayEntities() = TrashCanDisplays.fallbackDisplays(this)

    private fun scheduleCompatClear() {
        if (compatClearScheduled) return
        compatClearScheduled = true
        Bukkit.getScheduler().runTask(VeryManyUtilitiesAddon.instance, Runnable {
            compatClearScheduled = false
            compatInventory.setItem(UpdateReason.SUPPRESSED, 0, null)
        })
    }

    override fun getVirtualInventories(): Map<String, VirtualInventory> =
        mapOf(COMPAT_INVENTORY to compatInventory)

    override fun onBlockBreak(drops: MutableList<ItemStack>, context: BlockBreakContext) {
        // 垃圾桶不留掉落物（覆盖 VirtualInventoryRebarBlock 默认的"吐出库存"）。
        compatInventory.setItem(UpdateReason.SUPPRESSED, 0, null)
    }

    override fun postInitialise() {
        // 读盘恢复的虚拟库存物品不经过 postUpdateHandler（Rebar 用 SUPPRESSED 强制 set）。
        // 这里补一刀清空，避免它留在兼容槽里过夜。
        if (compatInventory.getItems().any { it != null }) {
            for (slot in 0 until compatInventory.size) {
                compatInventory.setItem(UpdateReason.SUPPRESSED, slot, null)
            }
        }

        // 物流组不持久化，放置与加载两条路径都需要重建；重复初始化时避免重复注册报错。
        if (getLogisticGroup(INPUT_GROUP) == null) {
            createLogisticGroup(
                INPUT_GROUP,
                LogisticGroup(LogisticGroupType.INPUT, TrashLogisticSlot)
                    .withFilter { !it.isEmpty && !it.type.isAir },
            )
        }

        // 兜底：若旧数据缺少 cargo_block_data，补回默认的六面输入配置。
        if (cargoLogisticGroups.isEmpty()) {
            for (face in IMMEDIATE_FACES) {
                addCargoLogisticGroup(face, INPUT_GROUP)
            }
            cargoTransferRate = CARGO_TRANSFER_RATE
        }
    }

    /**
     * 右键交互：仅主手、仅右键方块，且手中确实持有物品时触发。
     * 先拒绝方块与物品交互（阻止原版把物品方块放到垃圾桶上或触发其它使用逻辑），再销毁整组手持物品。
     * 空手右键直接放行，不做任何事。
     */
    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractedWith(event: PlayerInteractEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        if (event.useInteractedBlock() == Event.Result.DENY) return

        val held = event.item
        if (held == null || held.isEmpty || held.type.isAir) return

        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        // 关闭本次交互，防止二次处理（副手 / 方块放置）。
        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)

        player.inventory.setItem(EquipmentSlot.HAND, null)

        val center = block.location.toCenterLocation()
        block.world.playSound(center, Sound.ENTITY_ITEM_BREAK, SoundCategory.BLOCKS, 1.0f, 0.8f)
        block.world.spawnParticle(
            Particle.POOF,
            center,
            8,
            0.25,
            0.25,
            0.25,
            0.02,
        )
        player.swingHand(EquipmentSlot.HAND)
    }

    /**
     * 永不保存的输入槽：始终视为空且容量无限，写入时直接丢弃。
     *
     * `CargoRebarBlock.tickCargoFace` 的搬运条件为：
     * `targetAmount != targetMaxAmount && targetStack == null`（或与源同物品），随后
     * `canSet(...)` 通过即调用 `set(...)`。这里 [getItemStack] 恒为 null、[getAmount] 恒为 0、
     * [getMaxAmount] 为 [Long.MAX_VALUE]、[canSet] 恒真、[set] 为空操作，
     * 因此每次货运 tick 都会把源槽位应转移的数量直接消掉，且槽位永远不会被占满。
     */
    object TrashLogisticSlot : LogisticSlot {
        override fun getItemStack(): ItemStack? = null

        override fun getAmount(): Long = 0L

        override fun getMaxAmount(stack: ItemStack): Long = Long.MAX_VALUE

        override fun set(stack: ItemStack?, amount: Long) {
            // 直接丢弃。
        }

        override fun canSet(stack: ItemStack?, amount: Long): Boolean = true
    }

    companion object {
        const val INPUT_GROUP = "input"
        const val COMPAT_INVENTORY = "inventory"

        /** 每个 cargo tick 最多输出物品数；垃圾桶只接收不输出，设置一个常规值即可。 */
        const val CARGO_TRANSFER_RATE = 64

        /** 回退展示实体桶盖材质（普通垃圾桶：铁块，与物品的 item_model 回退材质一致）。 */
        val FALLBACK_LID_MATERIAL: Material = Material.IRON_BLOCK
    }
}

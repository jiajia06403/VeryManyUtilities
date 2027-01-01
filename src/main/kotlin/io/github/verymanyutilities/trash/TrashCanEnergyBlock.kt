package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.SimpleElectricRebarBlock
import io.github.pylonmc.rebar.electricity.nodes.ElectricAcceptorNode
import io.github.pylonmc.rebar.electricity.nodes.ElectricNodeType
import io.github.pylonmc.rebar.util.IMMEDIATE_FACES
import io.github.verymanyutilities.util.ResourcePackFallbackHolder
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 垃圾桶(能量)（复古 ExU Trash Can (Energy)）：
 * - 实现 [SimpleElectricRebarBlock]，六个面各创建一个 `ACCEPTOR` 电力端口，
 *   可接入 Pylon 电线；多余电力进入后被全部吸收并销毁（等价于无限输入速率）。
 * - 消费者优先取电，垃圾桶只吸收网络剩余电力，不会抢走其它机器的电。
 * - 没有右键交互。
 *
 * 外观：与 [TrashCanBlock] 一致——屏障载体 + 资源包立体桶形模型（贴图玩家）/
 * [TrashCanDisplays] 原版材质回退展示实体（其余玩家），桶盖为红石块以示区分。
 */
class TrashCanEnergyBlock : RebarBlock, SimpleElectricRebarBlock, ResourcePackFallbackHolder {

    /** 创造构造函数：在放置时创建六面受电端口。 */
    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        for (face in IMMEDIATE_FACES) {
            createSimpleElectricPort(ElectricNodeType.ACCEPTOR, face)
        }
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
    }

    /** 加载构造函数：电力节点由 ElectricRebarBlock 从 PDC 恢复。 */
    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

    override fun postLoad() {
        super.postLoad()
        // 旧版本垃圾桶的物理载体是红石块，先归一化为屏障，再补齐回退展示实体并切换可见性。
        TrashCanDisplays.normalizeCarrier(this)
        TrashCanDisplays.ensureDisplays(this, FALLBACK_LID_MATERIAL)
        applyFallbackVisibility()
    }

    override fun fallbackDisplayEntities() = TrashCanDisplays.fallbackDisplays(this)

    companion object {
        /** 回退展示实体桶盖材质（能量垃圾桶：红石块，与物品的 item_model 回退材质一致）。 */
        val FALLBACK_LID_MATERIAL: Material = Material.REDSTONE_BLOCK
    }

    /**
     * 受电处理器不持久化，放置与加载两条路径都需要重新注册。
     * 返回全部传入功率表示来者不拒，并将其从网络中扣除（即销毁）。
     */
    override fun postInitialise() {
        for (node in electricNodes) {
            if (node is ElectricAcceptorNode) {
                node.onAccept { power -> power }
            }
        }
    }
}

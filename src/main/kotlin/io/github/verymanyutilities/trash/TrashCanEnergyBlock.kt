package io.github.verymanyutilities.trash

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.SimpleElectricRebarBlock
import io.github.pylonmc.rebar.electricity.nodes.ElectricAcceptorNode
import io.github.pylonmc.rebar.electricity.nodes.ElectricNodeType
import io.github.pylonmc.rebar.util.IMMEDIATE_FACES
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer

/**
 * 垃圾桶(能量)（复古 ExU Trash Can (Energy)）：
 * - 实现 [SimpleElectricRebarBlock]，六个面各创建一个 `ACCEPTOR` 电力端口，
 *   可接入 Pylon 电线；多余电力进入后被全部吸收并销毁（等价于无限输入速率）。
 * - 消费者优先取电，垃圾桶只吸收网络剩余电力，不会抢走其它机器的电。
 * - 没有右键交互。
 */
class TrashCanEnergyBlock : RebarBlock, SimpleElectricRebarBlock {

    /** 创造构造函数：在放置时创建六面受电端口。 */
    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        for (face in IMMEDIATE_FACES) {
            createSimpleElectricPort(ElectricNodeType.ACCEPTOR, face)
        }
    }

    /** 加载构造函数：电力节点由 ElectricRebarBlock 从 PDC 恢复。 */
    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc)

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

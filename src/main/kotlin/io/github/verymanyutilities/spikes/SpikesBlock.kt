package io.github.verymanyutilities.spikes

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.verymanyutilities.VmuKeys
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType

/**
 * 锥刺（复刻 ExU2 `BlockSpike`）：
 *
 * 物理方块是一个不可见的 [org.bukkit.Material.BARRIER]（不可见、可在任意面放置、可被挖掘）。
 * 放置后的外观完全由客户端资源包的锥刺模型呈现（Rebar 方块贴图实体按 [getBlockTextureProperties]
 * 暴露的 `apex` 属性选择对应朝向的模型）：
 * - 模型与物品图标一致（16 层阶梯四棱锥 + 1/16 底板），形变与贴图也一致；
 * - **未安装资源包时方块完全不可见**（BARRIER 没有默认外观），这是资源包化方案的取舍。
 *
 * 贴地 / 贴墙 / 贴顶放置时由 [apex] 决定锥尖朝向（= 放置时点击的方块面）；
 * apex 仅在放置时确定、之后不再变化，因此无需刷新任何实体。
 * 伤害与各类型的特殊效果由 [SpikesManager] 处理。
 */
class SpikesBlock : RebarBlock {

    /** 本方块的锥刺类型（由注册 key 决定）。 */
    internal val type: SpikeType get() = SpikeType.byKey(key) ?: SpikeType.WOOD

    /** 锥尖所指的方向，即放置时点击的方块面；贴地时为 UP。 */
    internal var apex: BlockFace = BlockFace.UP
        private set

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        apex = inferApex(context)
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        apex = pdc.get(VmuKeys.SPIKE_APEX, PersistentDataType.STRING)
            ?.let { runCatching { BlockFace.valueOf(it) }.getOrNull() }
            ?.takeIf { it in CARTESIAN_FACES }
            ?: BlockFace.UP
    }

    override fun write(pdc: PersistentDataContainer) {
        pdc.set(VmuKeys.SPIKE_APEX, PersistentDataType.STRING, apex.name)
    }

    /**
     * 暴露锥尖朝向给资源包：`apex=up/down/north/south/east/west`（取值与
     * gen_blocks 的 `SPIKE_APEXES` 一致），资源包据此选择对应朝向的模型。
     * apex 仅放置时确定，之后不变，无需刷新。
     */
    override fun getBlockTextureProperties(): MutableMap<String, Pair<String, Int>> =
        mutableMapOf("apex" to (apex.name.lowercase() to APEX_VALUE_COUNT))

    /**
     * 锥尖方向 = 放置时点击的那个面。
     *
     * ExU2 的 `ROTATION_ALL`（底板所在的一侧）取 `facing.getOpposite()`，而 `facing` 是
     * 「被点击方块 → 放置位置」的方向，因此锥尖恰好指向被点击的那一面：
     * 贴地放置时锥尖朝上，贴墙放置时锥尖朝墙外。
     */
    private fun inferApex(context: BlockCreateContext): BlockFace {
        val place = context as? BlockCreateContext.PlayerPlace ?: return BlockFace.UP
        val against = place.event.blockAgainst
        val placed = place.event.blockPlaced
        return when {
            placed.y - against.y == 1 -> BlockFace.UP
            placed.y - against.y == -1 -> BlockFace.DOWN
            placed.z - against.z == 1 -> BlockFace.SOUTH
            placed.z - against.z == -1 -> BlockFace.NORTH
            placed.x - against.x == 1 -> BlockFace.EAST
            placed.x - against.x == -1 -> BlockFace.WEST
            else -> BlockFace.UP
        }
    }

    companion object {
        /** `apex` 属性的可能取值数（up/down/north/south/east/west）。 */
        private const val APEX_VALUE_COUNT = 6

        private val CARTESIAN_FACES = setOf(
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
        )
    }
}

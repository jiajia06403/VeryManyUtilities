package io.github.verymanyutilities.spikes

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.util.ResourcePackFallbackHolder
import io.github.verymanyutilities.util.ResourcePackFallbacks
import org.bukkit.Location
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Display
import org.bukkit.persistence.PersistentDataContainer
import org.bukkit.persistence.PersistentDataType
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * 锥刺（复刻 ExU2 `BlockSpike`）：
 *
 * 物理方块是一个不可见的 [org.bukkit.Material.BARRIER]（不可见、可在任意面放置、可被挖掘）。
 * 可见外观分两套，按玩家是否使用资源包二选一（互斥由 [ResourcePackFallbackHolder] 保证）：
 * - **资源包模型**（Rebar 方块贴图实体）：按 [getBlockTextureProperties] 暴露的 `apex`
 *   属性选择对应朝向的 16 层阶梯锥形模型，贴图与物品图标一致；
 * - **回退展示实体**（[EntityHolderRebarBlock] 持久化的 BlockDisplay）：底板 + 8 层逐级收缩的
 *   锥体方块（对应锥刺类型的原版材质），形状与资源包模型一致，供未安装 / 未启用资源包的玩家观看。
 *
 * 贴地 / 贴墙 / 贴顶放置时由 [apex] 决定锥尖朝向（= 放置时点击的方块面）。
 * 伤害与各类型的特殊效果由 [SpikesManager] 处理。
 */
class SpikesBlock : RebarBlock, EntityHolderRebarBlock, ResourcePackFallbackHolder {

    /** 本方块的锥刺类型（由注册 key 决定）。 */
    internal val type: SpikeType get() = SpikeType.byKey(key) ?: SpikeType.WOOD

    /** 锥尖所指的方向，即放置时点击的方块面；贴地时为 UP。 */
    internal var apex: BlockFace = BlockFace.UP
        private set

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        apex = inferApex(context)
        syncDisplays()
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

    override fun postLoad() {
        // 区块重载：补齐缺失的展示实体、修正旧版本展示实体的形变，并按玩家设置切换可见性。
        syncDisplays()
        applyFallbackVisibility()
    }

    /**
     * 暴露锥尖朝向给资源包：`apex=up/down/north/south/east/west`（取值与
     * gen_blocks 的 `SPIKE_APEXES` 一致），资源包据此选择对应朝向的模型。
     * apex 仅放置时确定，之后不变，无需刷新。
     */
    override fun getBlockTextureProperties(): MutableMap<String, Pair<String, Int>> =
        mutableMapOf("apex" to (apex.name.lowercase() to APEX_VALUE_COUNT))

    // ------------------------------------------------------------------
    // 回退展示实体（未使用资源包的玩家看到的原版材质锥形）
    // ------------------------------------------------------------------

    /** 补齐缺失的展示实体，并重新应用已存在实体的变换（修正旧版本遗留的错误形变）。 */
    private fun syncDisplays() {
        if (!isChunkLoaded) return
        val center = block.location.toCenterLocation()
        val data = type.material.createBlockData()
        val rotation = rotationFor(apex)
        ensureDisplay(PLATE_ENTITY, center, data, plateTransform(rotation))
        for (index in 0 until CONE_LAYERS) {
            ensureDisplay(layerName(index), center, data, layerTransform(rotation, index))
        }
    }

    private fun ensureDisplay(name: String, center: Location, data: org.bukkit.block.data.BlockData, transform: TransformBuilder) {
        val existing = getHeldEntity(BlockDisplay::class.java, name)
        if (existing != null) {
            // 兼容旧版本已放置的锥刺：展示实体持久化了旧变换矩阵，这里重新应用以修正形变。
            existing.setTransformationMatrix(transform.buildForBlockDisplay())
            ResourcePackFallbacks.applyVisibility(existing)
            return
        }
        val display = BlockDisplayBuilder()
            .blockData(data)
            .transformation(transform)
            .viewRange(VIEW_RANGE)
            .persistent(true)
            .build(center)
        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)
        addEntity(name, display)
        ResourcePackFallbacks.applyVisibility(display)
    }

    override fun fallbackDisplayEntities(): List<Display> =
        (listOf(PLATE_ENTITY) + (0 until CONE_LAYERS).map(::layerName))
            .mapNotNull { getHeldEntity(Display::class.java, it) }

    /** 底座：1×1 底板，厚 1/16 格，中心位于方块底面起 [BASE_THICKNESS] / 2 处。 */
    private fun plateTransform(rotation: Quaternionf): TransformBuilder =
        orientedTransform(rotation, BASE_THICKNESS / 2.0, 1.0, BASE_THICKNESS, 1.0)

    /**
     * 第 [index] 层锥体：高度为 [LAYER_THICKNESS]，边长取该层中点高度处的理论锥体截面宽度
     * （从底座顶面宽度 1 线性收缩到顶面宽度 0），逐层堆叠即为锥形。
     */
    private fun layerTransform(rotation: Quaternionf, index: Int): TransformBuilder {
        val height = BASE_THICKNESS + (index + 0.5) * LAYER_THICKNESS
        val width = 1.0 - (index + 0.5) / CONE_LAYERS
        return orientedTransform(rotation, height, width, LAYER_THICKNESS, width)
    }

    /**
     * 在局部 +Y 轴方向、距方块底面 [height] 处放置一个尺寸为 [sx]×[sy]×[sz] 的方块，
     * 并把整个模型从 +Y 旋转到锥尖方向 [rotation]。
     *
     * TransformBuilder 的合成顺序为 T * R * S * T(-0.5)：模型先以方块中心为原点缩放，
     * 再旋转，最后平移；因此缩放与旋转都以方块中心 / 锥轴为基准。
     */
    private fun orientedTransform(
        rotation: Quaternionf,
        height: Double,
        sx: Double,
        sy: Double,
        sz: Double,
    ): TransformBuilder {
        val offset = rotation.transform(Vector3f(0.0f, (height - 0.5).toFloat(), 0.0f))
        return TransformBuilder()
            .translate(offset.x.toDouble(), offset.y.toDouble(), offset.z.toDouble())
            .rotate(rotation)
            .scale(sx, sy, sz)
    }

    private fun layerName(index: Int): String = "layer_$index"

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
        /** 底座厚度（格），对应 ExU2 的 1/16 底板。 */
        private const val BASE_THICKNESS = 1.0 / 16.0

        /** 锥体总高（格），从底座顶面到锥尖：15/16。 */
        private const val CONE_HEIGHT = 1.0 - BASE_THICKNESS

        /** 锥体分层数。层数越多，阶梯状锥面越接近光滑的四棱锥。 */
        private const val CONE_LAYERS = 8

        /** 每层高度。 */
        private const val LAYER_THICKNESS = CONE_HEIGHT / CONE_LAYERS

        /** 底座展示实体在 [EntityHolderRebarBlock] 中的名字。 */
        private const val PLATE_ENTITY = "plate"

        /** 展示实体的可见距离倍率（1.0 为原版默认值）。 */
        private const val VIEW_RANGE = 1.0f

        /** `apex` 属性的可能取值数（up/down/north/south/east/west）。 */
        private const val APEX_VALUE_COUNT = 6

        private val CARTESIAN_FACES = setOf(
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
        )

        /** 把模型局部 +Y（锥尖方向）旋转到 [face] 的四元数。 */
        private fun rotationFor(face: BlockFace): Quaternionf = when (face) {
            BlockFace.DOWN -> Quaternionf().rotationX(Math.PI.toFloat())
            BlockFace.NORTH -> Quaternionf().rotationX((-Math.PI / 2).toFloat())
            BlockFace.SOUTH -> Quaternionf().rotationX((Math.PI / 2).toFloat())
            BlockFace.EAST -> Quaternionf().rotationZ((-Math.PI / 2).toFloat())
            BlockFace.WEST -> Quaternionf().rotationZ((Math.PI / 2).toFloat())
            else -> Quaternionf()
        }
    }
}

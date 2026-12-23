package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.EntityHolderRebarBlock
import io.github.pylonmc.rebar.entity.display.BlockDisplayBuilder
import io.github.pylonmc.rebar.entity.display.transform.TransformBuilder
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.type.Slab
import org.bukkit.block.data.type.Speleothem
import org.bukkit.persistence.PersistentDataContainer

/**
 * 锥刺（复古 ExU 尖刺板）：
 *
 * 本体是一个磨制黑石下半台阶，台阶顶面上用多块 [org.bukkit.entity.BlockDisplay]
 * 拼出一片高低错落的滴水石锥（[Material.POINTED_DRIPSTONE]，`thickness=tip`、朝上）。
 * 展示实体通过 [EntityHolderRebarBlock] 登记，随方块一起持久化并随方块破坏清理。
 *
 * 伤害逻辑由 [SpikesManager] 周期性执行。
 */
class SpikesBlock : RebarBlock, EntityHolderRebarBlock {

    /** 模型完全由展示实体实现，不需要 Rebar 的默认方块贴图实体。 */
    override var disableBlockTextureEntity = true

    @Suppress("unused")
    constructor(block: Block, context: BlockCreateContext) : super(block, context) {
        normalizeBlockData()
        spawnMissingDisplays()
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : super(block, pdc) {
        normalizeBlockData()
    }

    /**
     * 玩家用台阶物品放置时，原版可能把方块变成上半台阶或双台阶（或含水）。
     * 这里统一修正为普通下半台阶，避免展示模型与伤害判定错位。
     */
    private fun normalizeBlockData() {
        val slab = Material.POLISHED_BLACKSTONE_SLAB.createBlockData() as Slab
        slab.type = Slab.Type.BOTTOM
        slab.isWaterlogged = false
        if (block.blockData != slab) {
            block.setBlockData(slab, false)
        }
    }

    /**
     * 区块重新加载后，[EntityHolderRebarBlock] 会从方块 PDC 恢复已登记实体的 UUID，
     * 持久化的展示实体会随区块一起加载，因此正常情况下这里什么都不做。
     * 只有在个别展示实体条目丢失（例如被外部清除）时才补齐，避免重复生成或永久丢失。
     */
    override fun postLoad() {
        spawnMissingDisplays()
    }

    private fun spawnMissingDisplays() {
        if (!isChunkLoaded) return
        val center = block.location.toCenterLocation()
        SPIKE_LAYOUT.forEachIndexed { index, spec ->
            val name = displayName(index)
            if (getHeldEntityUuid(name) == null) {
                spawnDisplay(name, center, spec)
            }
        }
    }

    private fun spawnDisplay(name: String, center: Location, spec: SpikeSpec) {
        val dripstone = Material.POINTED_DRIPSTONE.createBlockData() as Speleothem
        dripstone.verticalDirection = BlockFace.UP
        // tip 的模型是底部约 11/16 格高、向上收尖的细锥，最适合做金属/石质尖刺。
        dripstone.thickness = Speleothem.Thickness.TIP
        dripstone.isWaterlogged = false

        // 展示实体位于方块中心；buildForBlockDisplay 会把变换中心修正到方块中心。
        // 尖刺底部（模型局部 y = 0）对齐台阶顶面（方块中心高度），并向下嵌入 0.02 格避免悬空缝隙。
        val baseOffset = spec.height * 0.5 - SPIKE_EMBED
        val transform = TransformBuilder()
            .translate(spec.x, baseOffset, spec.z)
            .rotate(0.0f, Math.toRadians(spec.yaw.toDouble()).toFloat(), 0.0f)
            .scale(spec.width, spec.height, spec.width)

        val display = BlockDisplayBuilder()
            .blockData(dripstone)
            .transformation(transform)
            .viewRange(VIEW_RANGE)
            .persistent(true)
            .build(center)

        // 展示实体只用于视觉：不受重力、不发声、不可被伤害。
        display.setGravity(false)
        display.setSilent(true)
        display.setInvulnerable(true)
        display.setPersistent(true)

        addEntity(name, display)
    }

    private fun displayName(index: Int): String = "spike_$index"

    /** 单根尖刺的布局：相对方块中心的水平偏移、高度缩放、粗细缩放与绕 Y 轴旋转角度。 */
    private data class SpikeSpec(
        val x: Double,
        val z: Double,
        val height: Double,
        val width: Double,
        val yaw: Float,
    )

    companion object {
        /** 尖刺底部嵌入台阶顶面的深度，避免模型与台阶之间出现悬空缝隙。 */
        private const val SPIKE_EMBED = 0.02

        /** 展示实体的可见距离倍率（1.0 为原版默认值）。 */
        private const val VIEW_RANGE = 1.0f

        /** 8 根错落排布的尖刺，底部均在台阶顶面以内，形成一片尖刺而不是单根。 */
        private val SPIKE_LAYOUT = listOf(
            SpikeSpec(x = -0.22, z = -0.18, height = 1.10, width = 0.95, yaw = 20.0f),
            SpikeSpec(x = 0.02, z = -0.24, height = 1.35, width = 1.00, yaw = 65.0f),
            SpikeSpec(x = 0.24, z = -0.12, height = 1.00, width = 0.90, yaw = 35.0f),
            SpikeSpec(x = -0.26, z = 0.08, height = 0.92, width = 0.88, yaw = 80.0f),
            SpikeSpec(x = -0.02, z = 0.02, height = 1.30, width = 1.02, yaw = 45.0f),
            SpikeSpec(x = 0.20, z = 0.16, height = 1.08, width = 0.94, yaw = 10.0f),
            SpikeSpec(x = -0.12, z = 0.26, height = 0.88, width = 0.86, yaw = 55.0f),
            SpikeSpec(x = 0.08, z = 0.28, height = 0.96, width = 0.90, yaw = 30.0f),
        )
    }
}

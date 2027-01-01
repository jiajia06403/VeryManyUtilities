package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.block.MultiblockStructure
import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.block.interfaces.SimpleRebarMultiblock
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.BlockData
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataContainer

/**
 * 伪逆仪式的多方块核心：以原版信标为物理方块的 Rebar 方块。
 *
 * 结构完全交给 Rebar 的 [SimpleRebarMultiblock] 系统判定：
 * - 信标为原点（固定朝北，因为四箱祭品按东南西北区分）；
 * - 周围 9×9 螺旋：40 个红石线（任意红石线状态）+ 40 个绊线（任意绊线状态）；
 * - 四个箱子分别位于信标北 / 东 / 南 / 西 5 格处，并带标签供仪式逻辑读取祭品。
 *
 * 未成形时会由 Rebar 自动生成幽灵方块提示位置与对错，成形后自动移除。
 * 玩家仍然用原版信标搭建仪式；首次用已激活徽章 Shift+右键信标时将其登记为 Rebar 方块，
 * 之后结构的成形 / 破坏完全由 Rebar 多方块缓存跟踪。
 */
class RitualBeaconBlock(
    block: Block,
    context: BlockCreateContext,
) : RebarBlock(block, context), SimpleRebarMultiblock {

    /** 保留原版信标外观，不生成 Rebar 自定义方块贴图实体。 */
    override var disableBlockTextureEntity = true

    override val structure: MultiblockStructure get() = STRUCTURE

    init {
        // 四箱祭品有方向含义，固定以北方为基准，不允许旋转。
        facing = BlockFace.NORTH
    }

    @Suppress("unused")
    constructor(block: Block, pdc: PersistentDataContainer) : this(
        block,
        BlockCreateContext.Default(block = block),
    )

    /** 破坏时退回原版信标（本方块没有对应的自定义物品）。 */
    override fun getDropItem(context: BlockBreakContext): ItemStack? =
        if (context.normallyDrops) ItemStack.of(Material.BEACON) else null

    override fun getPickItem(player: Player, includeData: Boolean): ItemStack = ItemStack.of(Material.BEACON)

    companion object {
        const val LABEL_NORTH_CHEST = "north_chest"
        const val LABEL_EAST_CHEST = "east_chest"
        const val LABEL_SOUTH_CHEST = "south_chest"
        const val LABEL_WEST_CHEST = "west_chest"

        val CHEST_LABELS = listOf(
            LABEL_NORTH_CHEST, LABEL_EAST_CHEST, LABEL_SOUTH_CHEST, LABEL_WEST_CHEST,
        )

        /** 四方位箱子相对信标的偏移，顺序：北、东、南、西。 */
        val CHEST_OFFSETS = listOf(0 to -5, 5 to 0, 0 to 5, -5 to 0)

        // 9×9 螺旋（相对信标 dx = -4..4, dz = -4..4；R=红石线，S=绊线，'.'=中心信标位置留空）。
        private val SPIRAL_GRID = listOf(
            "RRRRRRRRS",
            "SSSSSSSRS",
            "SRRRRRSRS",
            "SRSSSRSRS",
            "SRSR.RSRS",
            "SRSRSSSRS",
            "SRSRRRRRS",
            "SRSSSSSSS",
            "SRRRRRRRR",
        )

        val REDSTONE_OFFSETS: List<Pair<Int, Int>> = buildList {
            for (z in 0 until 9) {
                for (x in 0 until 9) {
                    if (SPIRAL_GRID[z][x] == 'R') add((x - 4) to (z - 4))
                }
            }
        }

        val STRING_OFFSETS: List<Pair<Int, Int>> = buildList {
            for (z in 0 until 9) {
                for (x in 0 until 9) {
                    if (SPIRAL_GRID[z][x] == 'S') add((x - 4) to (z - 4))
                }
            }
        }

        private val STRUCTURE: MultiblockStructure = buildStructure()

        /**
         * 通过字符串解析得到只约束方块类型的 BlockData：`CraftBlockData.matches` 只比较
         * 字符串中显式列出的属性，因此可匹配任意连接状态的红石线 / 绊线。
         */
        private fun typeOnly(material: Material): BlockData =
            Bukkit.createBlockData("minecraft:${material.key.key}")

        private fun buildStructure(): MultiblockStructure {
            val structure = MultiblockStructure()
            val redstone = io.github.pylonmc.rebar.block.interfaces.SimpleRebarMultiblock.MultiblockComponent.of(
                listOf(typeOnly(Material.REDSTONE_WIRE)), emptyList(),
            )
            val string = io.github.pylonmc.rebar.block.interfaces.SimpleRebarMultiblock.MultiblockComponent.of(
                listOf(typeOnly(Material.TRIPWIRE)), emptyList(),
            )
            val chest = io.github.pylonmc.rebar.block.interfaces.SimpleRebarMultiblock.MultiblockComponent.of(
                listOf(typeOnly(Material.CHEST)), emptyList(),
            )

            for ((dx, dz) in REDSTONE_OFFSETS) structure.add(dx, 0, dz, redstone)
            for ((dx, dz) in STRING_OFFSETS) structure.add(dx, 0, dz, string)
            for ((label, offset) in CHEST_LABELS.zip(CHEST_OFFSETS)) {
                structure.add(label, offset.first, 0, offset.second, chest)
            }
            return structure
        }
    }
}

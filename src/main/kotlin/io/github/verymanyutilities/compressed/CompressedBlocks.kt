package io.github.verymanyutilities.compressed

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 压缩方块材料类型（ExU2 1.10.2 的 Compressed Blocks：圆石、泥土、沙砾、沙子、下界岩）。
 *
 * @property id 物品 key 中间的材料段：`compressed_<id>_<tier>`，同时用于语言 key。
 * @property material 方块与物品的材质；Rebar 要求可放置物品与目标方块材质一致。
 * @property base tier 1 的合成原料（原版物品）。
 */
internal enum class CompressedType(
    val id: String,
    val material: Material,
    val base: Material,
) {
    COBBLESTONE("cobblestone", Material.COBBLESTONE, Material.COBBLESTONE),
    DIRT("dirt", Material.DIRT, Material.DIRT),
    GRAVEL("gravel", Material.GRAVEL, Material.GRAVEL),
    SAND("sand", Material.SAND, Material.SAND),
    NETHERRACK("netherrack", Material.NETHERRACK, Material.NETHERRACK),
    ;

    /** `compressed_<id>_<tier>`。 */
    fun key(tier: Int): NamespacedKey = VmuKeys.compressed(id, tier)
}

/**
 * 压缩方块模块入口：5 种材料 × 8 级压缩 = 40 个可放置的 Rebar 物品/方块，
 * 外加升压/降压配方、研究解锁与指南页。
 */
object CompressedBlocks {

    /** 压缩等级：1 = Compressed，…，8 = Octuple Compressed。 */
    internal val TIERS = 1..8

    /** 40 个压缩物品的 key（按材料、等级升序）。 */
    internal fun allKeys(): List<NamespacedKey> =
        CompressedType.entries.flatMap { type -> TIERS.map { tier -> type.key(tier) } }

    fun initialize() {
        registerItemsAndBlocks()
        CompressedRecipes.register()
        registerResearchAndGuide()
    }

    /**
     * 物品与方块必须用同一个 key 成对注册：
     * - 物品带 `withBlock(key)`，放置时 Rebar 才能通过物品 schema 找到对应方块 schema；
     * - 方块 schema 在注册时从物品注册表取同 key 的物品作为默认掉落/中键物品，
     *   所以物品必须先注册。
     */
    /** 压缩方块按材料统一开关：配置键 `compressed_<type>`，一次控制该材料全部 8 级。 */
    private fun isTypeEnabled(type: CompressedType): Boolean =
        VmuEnabled.isEnabled(NamespacedKey(VmuKeys.COMPRESSED.namespace, "compressed_${type.id}"))

    private fun registerItemsAndBlocks() {
        for (type in CompressedType.entries) {
            if (!isTypeEnabled(type)) continue
            for (tier in TIERS) {
                val key = type.key(tier)
                RebarItem.register(
                    CompressedBlockItem::class.java,
                    ItemStackBuilder.rebar(type.material, key).build(),
                ).withBlock(key)
            }
        }
        for (type in CompressedType.entries) {
            if (!isTypeEnabled(type)) continue
            for (tier in TIERS) {
                val key = type.key(tier)
                RebarBlock.register(CompressedBlock::class.java, type.material, key)
            }
        }
    }

    private fun registerResearchAndGuide() {
        // 只解锁实际注册成功的物品，避免悬空 key。
        val registered = allKeys().filter { it in RebarRegistry.ITEMS }
        if (registered.isEmpty()) return

        VmuResearch.register(
            VmuKeys.COMPRESSED,
            Material.COBBLESTONE,
            cost = 25,
            unlocks = registered,
        )

        // 40 个压缩方块统一收进根页上的「压缩方块」分类子页，避免撑爆平铺页。
        val guidePage = VmuGuide.addCategory(VmuKeys.COMPRESSED, CompressedType.COBBLESTONE.key(1))
        for (key in registered) VmuGuide.addItem(key, guidePage)
    }
}

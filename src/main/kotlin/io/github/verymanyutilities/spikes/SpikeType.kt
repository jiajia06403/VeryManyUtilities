package io.github.verymanyutilities.spikes

import io.github.verymanyutilities.VmuKeys
import net.kyori.adventure.key.Key
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag

/** 锥刺的特殊效果，复刻 ExU2 `BlockSpike.SpikeType`。 */
internal enum class SpikeSpecial {
    /** 木锥刺：生命值只剩 1 点（半颗心）时不再受伤，伤害永远不会致死。 */
    WOODEN,

    /** 普通伤害，无特殊效果。 */
    NONE,

    /** 金锥刺：被它杀死的生物会掉落经验。 */
    GOLDEN_XP,

    /** 钻石锥刺：被它杀死的生物会掉落仅限玩家击杀的物品，且不掉落经验。 */
    DIAMOND_LOOT,

    /** 创造锥刺：秒杀触碰到的生物且不产生任何掉落物。 */
    CREATIVE,
}

/**
 * 锥刺配方原料。
 *
 * - [Vanilla]：单个原版物品；
 * - [Tagged]：一个原版物品标签（任意木板 / 任意原木），注册时展开成具体材质列表；
 * - [Rebar]：一个 Rebar 物品（如本插件的「压缩圆石」）。
 */
internal sealed interface SpikeIngredient {
    data class Vanilla(val material: Material) : SpikeIngredient
    data class Tagged(val tag: Tag<Material>) : SpikeIngredient
    data class Rebar(val key: NamespacedKey) : SpikeIngredient
}

/**
 * 六种锥刺（ExU2 `wood / stone / iron / gold / diamond / creative`）。
 *
 * - [id]：物品 / 方块 key 与语言 key 的后缀，`spike_<id>`；
 * - [material]：展示实体与物品图标使用的材质（方块本体是 [Material.BARRIER]，不可见）；
 * - [defaultDamage]：每次触发的默认伤害（1 颗心 = 2.0），复刻 ExU2；
 * - 配方形状固定为 `" S " / "SIS" / "IBI"`（3 把剑 + 3 个材料 + 1 个块），产出 4 个。
 */
internal enum class SpikeType(
    val id: String,
    val material: Material,
    val defaultDamage: Double,
    val special: SpikeSpecial,
    val recipeSword: SpikeIngredient? = null,
    val recipeIngot: SpikeIngredient? = null,
    val recipeBlock: SpikeIngredient? = null,
    /** 是否提供合成配方（创造锥刺不提供）。 */
    val craftable: Boolean = true,
    /** 生存模式下能否被玩家破坏（创造锥刺沿用 ExU2 的不可破坏设定）。 */
    val breakableInSurvival: Boolean = true,
) {
    WOOD(
        "wood", Material.OAK_PLANKS, 1.0, SpikeSpecial.WOODEN,
        recipeSword = SpikeIngredient.Vanilla(Material.WOODEN_SWORD),
        recipeIngot = SpikeIngredient.Tagged(Tag.PLANKS),
        recipeBlock = SpikeIngredient.Tagged(Tag.LOGS),
    ),
    STONE(
        "stone", Material.STONE, 2.0, SpikeSpecial.NONE,
        recipeSword = SpikeIngredient.Vanilla(Material.STONE_SWORD),
        recipeIngot = SpikeIngredient.Vanilla(Material.COBBLESTONE),
        // ExU2 石锥刺使用 1 重压缩圆石（即本插件的 compressed_cobblestone_1）。
        recipeBlock = SpikeIngredient.Rebar(VmuKeys.compressed("cobblestone", 1)),
    ),
    IRON(
        "iron", Material.IRON_BLOCK, 4.0, SpikeSpecial.NONE,
        recipeSword = SpikeIngredient.Vanilla(Material.IRON_SWORD),
        recipeIngot = SpikeIngredient.Vanilla(Material.IRON_INGOT),
        recipeBlock = SpikeIngredient.Vanilla(Material.IRON_BLOCK),
    ),
    GOLD(
        "gold", Material.GOLD_BLOCK, 2.0, SpikeSpecial.GOLDEN_XP,
        recipeSword = SpikeIngredient.Vanilla(Material.GOLDEN_SWORD),
        recipeIngot = SpikeIngredient.Vanilla(Material.GOLD_INGOT),
        recipeBlock = SpikeIngredient.Vanilla(Material.GOLD_BLOCK),
    ),
    DIAMOND(
        "diamond", Material.DIAMOND_BLOCK, 8.0, SpikeSpecial.DIAMOND_LOOT,
        recipeSword = SpikeIngredient.Vanilla(Material.DIAMOND_SWORD),
        recipeIngot = SpikeIngredient.Vanilla(Material.DIAMOND),
        recipeBlock = SpikeIngredient.Vanilla(Material.DIAMOND_BLOCK),
    ),
    CREATIVE(
        "creative", Material.BEDROCK, 8000.0, SpikeSpecial.CREATIVE,
        craftable = false,
        breakableInSurvival = false,
    ),
    ;

    val key: NamespacedKey get() = VmuKeys.spike(id)

    /**
     * 物品图标使用的物品模型定义 id。
     *
     * 锥刺物品的本体是 [Material.BARRIER]（Rebar 要求物品材质与方块一致），
     * 因此用 `item_model` 组件把图标替换成对应材质的方块模型。
     * `item_model` 引用的是 `assets/minecraft/items/<id>.json` 的模型定义（如 `minecraft:iron_block`），
     * 而不是 `models/block/<id>.json` 的路径；写错会显示紫黑缺失模型方块。
     */
    val modelKey: Key get() = Key.key("minecraft", material.key.key)

    companion object {
        private val byId: Map<String, SpikeType> by lazy { entries.associateBy { it.id } }
        private val byKey: Map<NamespacedKey, SpikeType> by lazy { entries.associateBy { it.key } }

        fun byId(id: String?): SpikeType? = id?.let(byId::get)
        fun byKey(key: NamespacedKey): SpikeType? = byKey[key]
    }
}

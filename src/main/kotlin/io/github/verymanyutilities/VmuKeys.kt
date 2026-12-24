package io.github.verymanyutilities

import org.bukkit.NamespacedKey

/**
 * 所有注册表 key 与持久化数据 key 的唯一来源。
 *
 * 统一用 `by lazy`，避免在 `onEnable` 之前访问尚未赋值的插件实例。
 */
object VmuKeys {

    // ---- 物品 / 方块 / 配方 key ----
    val ANGEL_BLOCK: NamespacedKey by lazy { key("angel_block") }
    val SOUND_MUFFLER: NamespacedKey by lazy { key("sound_muffler") }
    val RAIN_MUFFLER: NamespacedKey by lazy { key("rain_muffler") }

    // ---- 研究 / 指南 ----
    /** 指南根页 `utilities`；同时作为分类页的公共前缀来源。 */
    val GUIDE_ROOT: NamespacedKey by lazy { key("utilities") }

    /** 建筑辅助：天使方块等。研究 key 与指南分类页 key 共用。 */
    val BUILDING: NamespacedKey by lazy { key("building") }

    /** 环境控制：消音器等。 */
    val ENVIRONMENT: NamespacedKey by lazy { key("environment") }

    // ---- 压缩方块 ----
    /** 压缩方块分类（研究 / 指南页 key）。 */
    val COMPRESSED: NamespacedKey by lazy { key("compressed") }

    /** 压缩方块：`compressed_<type>_<tier>`，tier 为 1..8。 */
    fun compressed(type: String, tier: Int): NamespacedKey = key("compressed_${type}_$tier")

    // ---- 垃圾桶（物流）----
    val TRASH_CAN: NamespacedKey by lazy { key("trash_can") }
    val TRASH_CAN_FLUID: NamespacedKey by lazy { key("trash_can_fluid") }
    val TRASH_CAN_ENERGY: NamespacedKey by lazy { key("trash_can_energy") }

    /** 物流分类（研究 / 指南页 key）。 */
    val LOGISTICS: NamespacedKey by lazy { key("logistics") }

    // ---- 锥刺（防御）----
    val SPIKES: NamespacedKey by lazy { key("spikes") }

    /** 防御分类（研究 / 指南页 key）。 */
    val DEFENSE: NamespacedKey by lazy { key("defense") }

    /** 锥刺：`spike_<type>`，type ∈ wood / stone / iron / gold / diamond / creative。 */
    fun spike(type: String): NamespacedKey = key("spike_$type")

    /** 锥刺朝向（锥尖方向）持久化 key。 */
    val SPIKE_APEX: NamespacedKey by lazy { key("spike_apex") }

    // ---- 诅咒之土 ----
    val CURSED_EARTH: NamespacedKey by lazy { key("cursed_earth") }

    /** 诅咒之土分类（研究 / 指南页 key，避免与物品 key 重名）。 */
    val CURSED: NamespacedKey by lazy { key("cursed") }

    // ---- 城堡门 ----
    /** 城堡门框架（所有填充变体共用此物品 / 方块 key）。 */
    val CASTLE_DOOR_FRAME: NamespacedKey by lazy { key("castle_door_frame") }

    /** 城堡门分类（研究 / 指南页 key）。 */
    val CASTLE: NamespacedKey by lazy { key("castle") }

    /** 城堡门填入的方块材质（物品 / 方块 PDC，完整方块 ID）。 */
    val CASTLE_DOOR_FILL: NamespacedKey by lazy { key("castle_door_fill") }

    /** 城堡门持久化状态 key。 */
    val CASTLE_DOOR_ACTIVE: NamespacedKey by lazy { key("castle_door_active") }
    val CASTLE_DOOR_VANISHED: NamespacedKey by lazy { key("castle_door_vanished") }
    val CASTLE_DOOR_TRANSITION: NamespacedKey by lazy { key("castle_door_transition") }

    // ---- 卓越火炬 ----
    val MAGNUM_TORCH: NamespacedKey by lazy { key("magnum_torch") }

    // ---- 分割徽章 / 不稳定金属 ----
    /** 分割徽章 / 伪逆徽章（同一物品 key，状态存于 PDC）。 */
    val DIVISION_SIGIL: NamespacedKey by lazy { key("division_sigil") }
    val UNSTABLE_INGOT: NamespacedKey by lazy { key("unstable_ingot") }
    val UNSTABLE_NUGGET: NamespacedKey by lazy { key("unstable_nugget") }
    val MOBIUS_INGOT: NamespacedKey by lazy { key("mobius_ingot") }

    /** 不稳定金属工具（声呐护目镜、建筑之杖按项目排除项不实现）。 */
    val HEALING_AXE: NamespacedKey by lazy { key("healing_axe") }
    val DESTRUCTION_PICKAXE: NamespacedKey by lazy { key("destruction_pickaxe") }
    val EROSION_SHOVEL: NamespacedKey by lazy { key("erosion_shovel") }
    val REVERSING_HOE: NamespacedKey by lazy { key("reversing_hoe") }
    val ETHERIC_SWORD: NamespacedKey by lazy { key("etheric_sword") }

    /** 不稳定金属分类（研究 / 指南页 key）。 */
    val UNSTABLE: NamespacedKey by lazy { key("unstable") }

    /** 徽章状态：0 未激活 / 1 已激活 / 2 伪逆。 */
    val SIGIL_STATE: NamespacedKey by lazy { key("sigil_state") }
    /** 徽章剩余使用次数（已激活 256；伪逆无限）。 */
    val SIGIL_USES: NamespacedKey by lazy { key("sigil_uses") }
    /** 不稳定金属锭的引爆时刻（世界 tick）。 */
    val UNSTABLE_EXPIRES_AT: NamespacedKey by lazy { key("unstable_expires_at") }
    /** 不稳定金属锭是否 freshly crafted（关闭合成界面时触发爆炸）。 */
    val UNSTABLE_FRESH: NamespacedKey by lazy { key("unstable_fresh") }
    /** 伪逆仪式生成的增益怪物标记。 */
    val PSEUDO_RITUAL_MOB: NamespacedKey by lazy { key("pseudo_ritual_mob") }
    /** 伪逆仪式怪物归属的玩家 UUID（隔离多个同时进行的仪式）。 */
    val PSEUDO_RITUAL_OWNER: NamespacedKey by lazy { key("pseudo_ritual_owner") }
    /** 伪逆仪式多方块核心（以原版信标为物理方块）。 */
    val RITUAL_BEACON: NamespacedKey by lazy { key("ritual_beacon") }

    private fun key(name: String): NamespacedKey = NamespacedKey(VeryManyUtilitiesAddon.instance, name)
}

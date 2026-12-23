package io.github.verymanyutilites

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

    /** 旧版单一样式城堡门 key：`castle_door_<style>`，仅保留 `quartz` 兼容既有存档。 */
    fun castleDoor(style: String): NamespacedKey = key("castle_door_$style")

    /** 城堡门分类（研究 / 指南页 key）。 */
    val CASTLE: NamespacedKey by lazy { key("castle") }

    /** 城堡门填入的方块材质（物品 / 方块 PDC，完整方块 ID）。 */
    val CASTLE_DOOR_FILL: NamespacedKey by lazy { key("castle_door_fill") }

    /** 城堡门持久化状态 key。 */
    val CASTLE_DOOR_ACTIVE: NamespacedKey by lazy { key("castle_door_active") }
    val CASTLE_DOOR_VANISHED: NamespacedKey by lazy { key("castle_door_vanished") }
    val CASTLE_DOOR_TRANSITION: NamespacedKey by lazy { key("castle_door_transition") }

    private fun key(name: String): NamespacedKey = NamespacedKey(VeryManyUtilitesAddon.instance, name)
}

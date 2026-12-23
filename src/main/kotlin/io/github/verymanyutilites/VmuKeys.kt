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
    val WATERING_CAN: NamespacedKey by lazy { key("watering_can") }
    val WATERING_CAN_REINFORCED: NamespacedKey by lazy { key("watering_can_reinforced") }

    // ---- 物品 PDC ----
    /** 洒水壶剩余水量（整数，0 表示空）；强化洒水壶为无限水，不读取该键。 */
    val WATER: NamespacedKey by lazy { key("water") }

    // ---- 研究 / 指南 ----
    /** 指南根页 `utilities`；同时作为分类页的公共前缀来源。 */
    val GUIDE_ROOT: NamespacedKey by lazy { key("utilities") }

    /** 建筑辅助：天使方块等。研究 key 与指南分类页 key 共用。 */
    val BUILDING: NamespacedKey by lazy { key("building") }

    /** 环境控制：消音器等。 */
    val ENVIRONMENT: NamespacedKey by lazy { key("environment") }

    /** 农业辅助：洒水壶与强化洒水壶等。 */
    val FARMING: NamespacedKey by lazy { key("farming") }

    private fun key(name: String): NamespacedKey = NamespacedKey(VeryManyUtilitesAddon.instance, name)
}

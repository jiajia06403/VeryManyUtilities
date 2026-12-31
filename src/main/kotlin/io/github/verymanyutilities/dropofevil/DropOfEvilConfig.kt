package io.github.verymanyutilities.dropofevil

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 邪恶点滴模块自己的配置（`settings/drop_of_evil.yml`）。
 *
 * 读取顺序：Rebar 设置文件 `settings/drop_of_evil.yml` → 内置资源文件 → 代码内置默认值。
 * 任一配置项缺失或非法时回退到该配置项的默认值；首次读取后缓存，修改后需重启（或重载插件）生效。
 */
internal object DropOfEvilConfig {

    /** 单次右键最多转换的方块数（含点击的那一格），防止配置过大造成卡顿。 */
    const val MAX_CONVERTED_BLOCKS = 64

    data class Settings(
        /** 凋灵骷髅被玩家击杀时的基础掉落几率（0..1，ExU2 为 0.1）。 */
        val dropChance: Double,
        /** 击杀者主手武器每级抢夺额外增加的掉落几率（ExU2 为每级 +0.1）。 */
        val lootingBonus: Double,
        /** 是否只在被玩家击杀时掉落（原版头颅类掉落需玩家击杀；ExU2 本体不限制击杀来源）。 */
        val requirePlayerKill: Boolean,
        /** 快速腐化的水平半径（格；1 表示以点击方块为中心的 3×3）。 */
        val convertRadius: Int,
        /** 快速腐化向点击方块上方延伸的格数（ExU2 为 2）。 */
        val convertVerticalUp: Int,
        /** 快速腐化向点击方块下方延伸的格数（ExU2 为 2）。 */
        val convertVerticalDown: Int,
        /**
         * 是否只腐化上方不遮挡的方块（近似 ExU2 的 `上方方块 lightOpacity ≤ 2` 判定）：
         * 目标方块正上方为不遮挡方块（空气、玻璃、植物等）时才转换，避免隔着石头 / 泥土层向内腐蚀。
         */
        val requireOpenAbove: Boolean,
    ) {
        /** 指定抢夺等级下的最终掉落几率（0..1）。 */
        fun dropChanceFor(lootingLevel: Int): Double =
            (dropChance + lootingLevel.coerceAtLeast(0) * lootingBonus).coerceIn(0.0, 1.0)
    }

    private const val DEFAULT_DROP_CHANCE = 0.1
    private const val DEFAULT_LOOTING_BONUS = 0.1
    private const val DEFAULT_REQUIRE_PLAYER_KILL = true
    private const val DEFAULT_CONVERT_RADIUS = 1
    private const val DEFAULT_CONVERT_VERTICAL_UP = 2
    private const val DEFAULT_CONVERT_VERTICAL_DOWN = 2
    private const val DEFAULT_REQUIRE_OPEN_ABOVE = true

    /** 配置段；两次回退都失败时为 null，此时全部使用代码内置默认值。 */
    private val section: ConfigSection? by lazy {
        loadSettingsSection(VmuKeys.DROP_OF_EVIL, "drop_of_evil")
    }

    val settings: Settings by lazy {
        val s = section
        Settings(
            dropChance = (s?.get("drop-chance", ConfigAdapter.DOUBLE, DEFAULT_DROP_CHANCE)
                ?: DEFAULT_DROP_CHANCE).coerceIn(0.0, 1.0),
            lootingBonus = (s?.get("looting-bonus", ConfigAdapter.DOUBLE, DEFAULT_LOOTING_BONUS)
                ?: DEFAULT_LOOTING_BONUS).coerceIn(0.0, 1.0),
            requirePlayerKill = s?.get("require-player-kill", ConfigAdapter.BOOLEAN, DEFAULT_REQUIRE_PLAYER_KILL)
                ?: DEFAULT_REQUIRE_PLAYER_KILL,
            convertRadius = (s?.get("convert-radius", ConfigAdapter.INTEGER, DEFAULT_CONVERT_RADIUS)
                ?: DEFAULT_CONVERT_RADIUS).coerceIn(0, 3),
            convertVerticalUp = (s?.get("convert-vertical-up", ConfigAdapter.INTEGER, DEFAULT_CONVERT_VERTICAL_UP)
                ?: DEFAULT_CONVERT_VERTICAL_UP).coerceIn(0, 4),
            convertVerticalDown = (s?.get("convert-vertical-down", ConfigAdapter.INTEGER, DEFAULT_CONVERT_VERTICAL_DOWN)
                ?: DEFAULT_CONVERT_VERTICAL_DOWN).coerceIn(0, 4),
            requireOpenAbove = s?.get("require-open-above", ConfigAdapter.BOOLEAN, DEFAULT_REQUIRE_OPEN_ABOVE)
                ?: DEFAULT_REQUIRE_OPEN_ABOVE,
        )
    }
}

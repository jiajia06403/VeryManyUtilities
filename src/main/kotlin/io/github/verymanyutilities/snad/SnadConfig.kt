package io.github.verymanyutilities.snad

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 子沙模块配置。
 *
 * 读取顺序：Rebar 设置文件 `settings/snad.yml` → 内置资源文件 → 代码内置默认值。
 * 任一配置项缺失或非法时回退到该配置项的默认值。
 */
object SnadConfig {

    /** 甘蔗 / 仙人掌在原版中自然生长的最大高度（格）。 */
    const val BASE_MAX_HEIGHT = 3

    /** 向上扫描植株列时的最大扫描高度（防止异常数据导致长循环）。 */
    const val MAX_SCAN_HEIGHT = 64

    /** 每 tick 最多成功处理的子沙数量（随机刻抽中后仍受此上限保护）；0 表示不限制。 */
    const val DEFAULT_MAX_GROWTH_PER_TICK = 0

    data class SnadSettings(
        /** 每次随机刻对上方作物额外推进的生长次数（0..20）。 */
        val growthTicks: Int,
        /** 甘蔗 / 仙人掌 / 海带在子沙上额外允许长出的高度（格）。 */
        val extraHeight: Int,
        /** 每 tick 最多成功触发多少次加速；0 表示不限制（与原模组一致）。 */
        val maxGrowthPerTick: Int,
    ) {
        /** 甘蔗 / 仙人掌 / 海带在子沙上可长到的最大高度（格）。 */
        val maxHeight: Int
            get() = BASE_MAX_HEIGHT + extraHeight
    }

    private const val DEFAULT_GROWTH_TICKS = 5
    private const val DEFAULT_EXTRA_HEIGHT = 3

    /** 配置段；两级回退都失败时为 null，此时全部使用代码内置默认值。 */
    private val section: ConfigSection? by lazy {
        loadSettingsSection(VmuKeys.SNAD, "snad")
    }

    val settings: SnadSettings by lazy {
        val s = section
        SnadSettings(
            growthTicks = (s?.get("growth-ticks", ConfigAdapter.INTEGER, DEFAULT_GROWTH_TICKS)
                ?: DEFAULT_GROWTH_TICKS).coerceIn(0, 20),
            extraHeight = (s?.get("extra-height", ConfigAdapter.INTEGER, DEFAULT_EXTRA_HEIGHT)
                ?: DEFAULT_EXTRA_HEIGHT).coerceIn(0, 16),
            maxGrowthPerTick = (s?.get(
                "max-growth-per-tick",
                ConfigAdapter.INTEGER,
                DEFAULT_MAX_GROWTH_PER_TICK,
            ) ?: DEFAULT_MAX_GROWTH_PER_TICK).coerceAtLeast(0),
        )
    }
}

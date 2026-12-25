package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 红石钟配置（`settings/redstone_clock.yml`）。
 *
 * `rate` 的数值含义与 Utilitarian 红石钟一致：完整周期 = 2 × rate tick。
 * 默认 rate 10 → 周期 20 tick（与 ExU 原版红石钟一致，脉冲仍固定 2 tick）。
 * 交互也与 Utilitarian 对齐：空手右键 +1（潜行 +10），超过 100 回到最小值，左键查看当前值。
 *
 * 与项目其他配置一致：首次读取后缓存，修改后需重启（或重载插件）生效。
 */
internal object RedstoneClockConfig {

    /** 默认频率（rate 10 → 20 tick 周期，对应原版红石钟）。 */
    const val DEFAULT_RATE = 10

    /** 频率上限（与 Utilitarian 一致，固定为 100，不开放配置）。 */
    const val MAX_RATE = 100

    /** 空手右键每次增加的频率。 */
    const val STEP = 1

    /** 潜行时空手右键每次增加的频率。 */
    const val SNEAK_STEP = 10

    private const val DEFAULT_MIN_RATE = 5

    /** 周期至少 4 tick（2 tick 脉冲 + 至少 2 tick 间隔），因此 rate 下限硬限制为 2。 */
    private const val HARD_MIN_RATE = 2

    /** 可调节的最小频率（默认 5，限制在 2–100）。 */
    val minRate: Int by lazy {
        val section = loadSettingsSection(VmuKeys.REDSTONE_CLOCK, "redstone_clock")
        (section?.get("min-rate", ConfigAdapter.INTEGER, DEFAULT_MIN_RATE) ?: DEFAULT_MIN_RATE)
            .coerceIn(HARD_MIN_RATE, MAX_RATE)
    }

    fun clampRate(value: Int): Int = value.coerceIn(minRate, MAX_RATE)

    /** 完整周期 tick 数（2 × rate）。 */
    fun periodTicks(rate: Int): Long = 2L * rate

    /** 放置后 / 脉冲关断后到下一次脉冲的间隔（周期减去固定的 2 tick 脉冲）。 */
    fun gapTicks(rate: Int): Long = periodTicks(rate) - RedstoneClockBlock.PULSE_DURATION
}

package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

// BUD 状态机取值（与 VmuKeys.BUD_MODE 的 BYTE 持久化一致）。
internal const val BUD_MODE_IDLE = 0
internal const val BUD_MODE_PULSE = 1
internal const val BUD_MODE_COOLDOWN = 2

/**
 * 方块更新检测器（普通 / 高级）共用的配置（`settings/bud.yml`）。
 *
 * 与项目其他配置一致：首次读取后缓存，修改后需重启（或重载插件）生效；
 * 配置缺失或读取失败时回退到代码内置默认值。
 */
internal object BudConfig {

    data class Settings(
        /** 脉冲输出持续的游戏刻数（默认 1，与 ExU 普通 BUD 一致；20 游戏刻 = 1 秒）。 */
        val pulseTicks: Long,
        /**
         * 脉冲结束后的冷却游戏刻数（默认 3，与 ExU 普通 BUD 一致；0 = 无冷却）。
         * 设为 > 0 时冷却期间收到的变化不会丢失，而是在冷却结束的瞬间补发一次脉冲。
         */
        val cooldownTicks: Long,
    )

    val settings: Settings by lazy {
        val section = loadSettingsSection(VmuKeys.BUD, "bud")
        val pulseTicks = section?.get("pulse-ticks", ConfigAdapter.LONG, DEFAULT_PULSE_TICKS)
            ?: DEFAULT_PULSE_TICKS
        val cooldownTicks = section?.get("cooldown-ticks", ConfigAdapter.LONG, DEFAULT_COOLDOWN_TICKS)
            ?: DEFAULT_COOLDOWN_TICKS
        Settings(
            pulseTicks = pulseTicks.coerceIn(1L, MAX_PULSE_TICKS),
            cooldownTicks = cooldownTicks.coerceIn(0L, MAX_COOLDOWN_TICKS),
        )
    }

    private const val DEFAULT_PULSE_TICKS = 1L
    private const val DEFAULT_COOLDOWN_TICKS = 3L
    private const val MAX_PULSE_TICKS = 200L
    private const val MAX_COOLDOWN_TICKS = 20L * 60L * 60L
}

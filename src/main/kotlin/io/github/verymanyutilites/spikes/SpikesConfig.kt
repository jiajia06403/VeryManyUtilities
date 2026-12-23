package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys

/**
 * 锥刺的配置（`settings/spikes.yml`）。
 *
 * 与 [io.github.verymanyutilites.VmuConfig] 一样，首次读取后缓存，修改后需重启（或重载插件）生效。
 * 各类型伤害默认值复刻 ExU2（木 1 / 石 2 / 铁 4 / 金 2 / 钻石 8 / 创造 8000）。
 */
internal object SpikesConfig {

    data class Settings(
        /** 伤害触发间隔（tick，20 tick = 1 秒；默认 10 tick = 0.5 秒，同 ExU2）。 */
        val intervalTicks: Long,
        /** 造成伤害时是否产生粒子。 */
        val particle: Boolean,
        /** 造成伤害时是否播放音效。 */
        val sound: Boolean,
        /** 各类型每次触发造成的伤害量（1 颗心 = 2.0）。 */
        val damages: Map<SpikeType, Double>,
    ) {
        fun damage(type: SpikeType): Double = damages[type] ?: type.defaultDamage
    }

    private const val MAX_DAMAGE = 100_000.0

    val settings: Settings by lazy {
        val section = settingsSection()
        val damageSection = section.getSection("damage")
        Settings(
            intervalTicks = section.get("interval-ticks", ConfigAdapter.LONG, 10L).coerceIn(1L, 200L),
            particle = section.get("particle", ConfigAdapter.BOOLEAN, true),
            sound = section.get("sound", ConfigAdapter.BOOLEAN, true),
            damages = SpikeType.entries.associateWith { type ->
                val value = damageSection?.get(type.id, ConfigAdapter.DOUBLE, type.defaultDamage)
                    ?: type.defaultDamage
                value.coerceIn(0.0, MAX_DAMAGE)
            },
        )
    }

    private fun settingsSection(): ConfigSection =
        runCatching { ConfigSection.fromSettings(VmuKeys.SPIKES) }.getOrElse { error ->
            VeryManyUtilitesAddon.instance.logger.warning(
                "读取配置 spikes.yml 失败，将使用内置默认值: ${error.message}"
            )
            ConfigSection.fromResource(VeryManyUtilitesAddon.instance, "settings/spikes.yml")
                ?: error("Missing bundled settings/spikes.yml")
        }
}

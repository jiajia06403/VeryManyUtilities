package io.github.verymanyutilites.spikes

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys

/**
 * 锥刺的配置（`settings/spikes.yml`）。
 *
 * 与 [io.github.verymanyutilites.VmuConfig] 一样，首次读取后缓存，修改后需重启（或重载插件）生效。
 */
internal object SpikesConfig {

    data class Settings(
        /** 每次触发造成的伤害量（1 颗心 = 2.0）。 */
        val damage: Double,
        /** 伤害触发间隔（tick）。 */
        val intervalTicks: Long,
        /** 造成伤害时是否产生粒子。 */
        val particle: Boolean,
        /** 造成伤害时是否播放音效。 */
        val sound: Boolean,
    )

    val settings: Settings by lazy {
        val section = settingsSection()
        Settings(
            damage = section.get("damage", ConfigAdapter.DOUBLE, 2.0).coerceIn(0.0, 100.0),
            intervalTicks = section.get("interval-ticks", ConfigAdapter.LONG, 10L).coerceIn(1L, 200L),
            particle = section.get("particle", ConfigAdapter.BOOLEAN, true),
            sound = section.get("sound", ConfigAdapter.BOOLEAN, true),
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

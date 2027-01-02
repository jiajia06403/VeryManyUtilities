package io.github.verymanyutilities.bedrockium

import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/** 基岩 / 基岩锭模块配置（`settings/bedrockium.yml`）。 */
object BedrockiumConfig {

    data class BedrockiumSettings(
        /** 背包内携带基岩类物品时给予的缓慢等级（0 = 缓慢 I，3 = 缓慢 IV）。 */
        val slownessAmplifier: Int,
        /** 缓慢效果持续时间（tick），每秒刷新一次。 */
        val slownessDurationTicks: Int,
        /** 每秒听到噪音的几率（0..1）。 */
        val noiseChance: Double,
        /** 噪音音量。 */
        val noiseVolume: Float,
        /** 噪音音调。 */
        val noisePitch: Float,
        /** 毁灭之镐破坏基岩所需时间（tick）。 */
        val bedrockBreakTicks: Int,
    )

    val settings: BedrockiumSettings by lazy {
        val section = loadSettingsSection(VmuKeys.BEDROCKIUM, "bedrockium")
        BedrockiumSettings(
            slownessAmplifier = (section?.get("slowness-amplifier", ConfigAdapter.INTEGER, 3) ?: 3).coerceIn(0, 255),
            slownessDurationTicks = (section?.get("slowness-duration-ticks", ConfigAdapter.INTEGER, 40) ?: 40).coerceIn(1, 200),
            noiseChance = (section?.get("noise-chance", ConfigAdapter.DOUBLE, 0.05) ?: 0.05).coerceIn(0.0, 1.0),
            noiseVolume = (section?.get("noise-volume", ConfigAdapter.DOUBLE, 0.8) ?: 0.8).coerceIn(0.0, 4.0).toFloat(),
            noisePitch = (section?.get("noise-pitch", ConfigAdapter.DOUBLE, 0.8) ?: 0.8).coerceIn(0.5, 2.0).toFloat(),
            bedrockBreakTicks = (section?.get("bedrock-break-ticks", ConfigAdapter.INTEGER, 188) ?: 188).coerceIn(1, 12000),
        )
    }
}

package io.github.verymanyutilites

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import org.bukkit.NamespacedKey
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 插件配置的唯一入口。
 *
 * 每个物品/方块使用自己的 Rebar 设置文件（`plugins/Rebar/settings/verymanyutilites/<key>.yml`），
 * 首次访问时由 Rebar 从 jar 的 `settings/` 复制出来。所有配置项在首次读取后缓存，
 * 修改后需重启（或重载插件）生效。
 */
object VmuConfig {

    data class AngelBlockSettings(
        /** 站立时最远放置距离（格）。 */
        val reach: Double,
        /** 潜行时最远放置距离（格）。 */
        val sneakReach: Double,
    )

    data class SoundMufflerSettings(
        /** 以消音器方块中心为球心的作用半径（格）。 */
        val radius: Double,
        /** 音量削减比例，0.9 表示降低 90%。 */
        val reduction: Double,
        /** 衰减后低于该音量的声音直接完全静音。 */
        val muteThreshold: Double,
        /** 消音时是否在消音器处产生黑烟粒子。 */
        val smoke: Boolean,
        /** 是否在控制台输出消音明细（调试用）。 */
        val debug: Boolean,
    )

    val angelBlock: AngelBlockSettings by lazy {
        val section = settings(VmuKeys.ANGEL_BLOCK, "angel_block")
        val reach = section.get("reach", ConfigAdapter.DOUBLE, 5.0).coerceIn(1.0, 8.0)
        val sneakReach = section.get("sneak-reach", ConfigAdapter.DOUBLE, 3.0).coerceIn(0.5, reach)
        AngelBlockSettings(reach, sneakReach)
    }

    data class RainMufflerSettings(
        /** 以雨声消音器方块中心为球心的作用半径（格）。 */
        val radius: Double,
    )

    val soundMuffler: SoundMufflerSettings by lazy {
        val section = settings(VmuKeys.SOUND_MUFFLER, "sound_muffler")
        SoundMufflerSettings(
            radius = section.get("radius", ConfigAdapter.DOUBLE, 8.0).coerceIn(0.5, 32.0),
            reduction = section.get("reduction", ConfigAdapter.DOUBLE, 0.9).coerceIn(0.0, 1.0),
            muteThreshold = section.get("mute-threshold", ConfigAdapter.DOUBLE, 0.02).coerceIn(0.0, 1.0),
            smoke = section.get("particle", ConfigAdapter.BOOLEAN, true),
            debug = section.get("debug", ConfigAdapter.BOOLEAN, false),
        )
    }

    val rainMuffler: RainMufflerSettings by lazy {
        val section = settings(VmuKeys.RAIN_MUFFLER, "rain_muffler")
        RainMufflerSettings(
            radius = section.get("radius", ConfigAdapter.DOUBLE, 64.0).coerceIn(1.0, 256.0),
        )
    }

    private fun settings(key: NamespacedKey, name: String): ConfigSection =
        loadSettingsSection(key, name) ?: error("Missing bundled settings/$name.yml")
}

/**
 * 统一的配置读取：优先 Rebar 设置文件，失败时回退到 jar 内置的 `settings/<name>.yml`。
 * 两级都不可用时返回 null，由调用方使用代码内置默认值。
 */
internal fun loadSettingsSection(key: NamespacedKey, name: String): ConfigSection? {
    val plugin = VeryManyUtilitesAddon.instance
    return runCatching { ConfigSection.fromSettings(key) }.getOrElse { error ->
        plugin.logger.warning("读取配置 $name.yml 失败，将使用内置默认值: ${error.message}")
        runCatching { ConfigSection.fromResource(plugin, "settings/$name.yml") }
            .onFailure { fallbackError ->
                plugin.logger.warning(
                    "内置配置 $name.yml 也不可用，将使用代码内置默认值: ${fallbackError.message}"
                )
            }
            .getOrNull()
    }
}

/** 去掉多余小数位：5.0 → "5"，2.5 → "2.5"。 */
fun formatNumber(value: Double): String {
    val rounded = (value * 100.0).roundToInt() / 100.0
    return if (abs(rounded - rounded.toLong()) < 1.0e-9) rounded.toLong().toString()
    else String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0').trimEnd('.')
}

/** 0.9 → "90%"，0.875 → "87.5%"。 */
fun formatPercent(ratio: Double): String {
    val percent = (ratio * 100.0 * 10.0).roundToInt() / 10.0
    return formatNumber(percent) + "%"
}

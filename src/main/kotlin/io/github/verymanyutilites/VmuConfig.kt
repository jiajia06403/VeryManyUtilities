package io.github.verymanyutilites

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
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
        /** 消音时是否在消音器处产生黑烟粒子。 */
        val smoke: Boolean,
        /** 同一消音器两次烟雾粒子的最小间隔（tick）。 */
        val smokeCooldownTicks: Int,
    )

    data class WateringCanSettings(
        /** 最大水量（格），无限水时仅用于占位。 */
        val capacity: Int,
        /** 每次成功浇水后消耗 1 格水的概率（0–1）。 */
        val useChance: Double,
        /** 作用范围为 `(2 × radius + 1) × (2 × radius + 1)`；1 = 3×3，2 = 5×5。 */
        val radius: Int,
        /** 每次浇水对每个可生长方块额外触发的随机刻次数。 */
        val growthTicks: Int,
        /** 是否可以用水源装水。 */
        val refillable: Boolean,
        /** 是否无需装水、无限使用（强化洒水壶）。 */
        val infinite: Boolean,
    )

    val angelBlock: AngelBlockSettings by lazy {
        val section = settings(VmuKeys.ANGEL_BLOCK, "angel_block")
        val reach = section.get("reach", ConfigAdapter.DOUBLE, 5.0).coerceIn(1.0, 8.0)
        val sneakReach = section.get("sneak-reach", ConfigAdapter.DOUBLE, 3.0).coerceIn(0.5, reach)
        AngelBlockSettings(reach, sneakReach)
    }

    val soundMuffler: SoundMufflerSettings by lazy {
        val section = settings(VmuKeys.SOUND_MUFFLER, "sound_muffler")
        SoundMufflerSettings(
            radius = section.get("radius", ConfigAdapter.DOUBLE, 8.0).coerceIn(0.5, 32.0),
            reduction = section.get("reduction", ConfigAdapter.DOUBLE, 0.9).coerceIn(0.0, 1.0),
            smoke = section.get("particle", ConfigAdapter.BOOLEAN, true),
            smokeCooldownTicks = section.get("particle-cooldown-ticks", ConfigAdapter.INTEGER, 4).coerceIn(0, 200),
        )
    }

    val wateringCan: WateringCanSettings by lazy {
        wateringCan(VmuKeys.WATERING_CAN, "watering_can", WateringCanSettings(
            capacity = 32,
            useChance = 0.25,
            radius = 1,
            growthTicks = 1,
            refillable = true,
            infinite = false,
        ))
    }

    val wateringCanReinforced: WateringCanSettings by lazy {
        wateringCan(VmuKeys.WATERING_CAN_REINFORCED, "watering_can_reinforced", WateringCanSettings(
            capacity = 0,
            useChance = 0.0,
            radius = 2,
            growthTicks = 3,
            refillable = false,
            infinite = true,
        ))
    }

    private fun wateringCan(
        key: org.bukkit.NamespacedKey,
        file: String,
        defaults: WateringCanSettings,
    ): WateringCanSettings {
        val section = settings(key, file)
        val infinite = section.get("infinite", ConfigAdapter.BOOLEAN, defaults.infinite)
        return WateringCanSettings(
            capacity = section.get("capacity", ConfigAdapter.INTEGER, defaults.capacity).coerceIn(1, 10_000),
            useChance = section.get("use-chance", ConfigAdapter.DOUBLE, defaults.useChance).coerceIn(0.0, 1.0),
            radius = section.get("radius", ConfigAdapter.INTEGER, defaults.radius).coerceIn(0, 8),
            growthTicks = section.get("growth-ticks", ConfigAdapter.INTEGER, defaults.growthTicks).coerceIn(1, 16),
            refillable = section.get("refillable", ConfigAdapter.BOOLEAN, defaults.refillable),
            infinite = infinite,
        )
    }

    private fun settings(key: org.bukkit.NamespacedKey, name: String): ConfigSection =
        runCatching { ConfigSection.fromSettings(key) }.getOrElse { error ->
            VeryManyUtilitesAddon.instance.logger.warning(
                "读取配置 $name.yml 失败，将使用内置默认值: ${error.message}"
            )
            ConfigSection.fromResource(VeryManyUtilitesAddon.instance, "settings/$name.yml")
                ?: error("Missing bundled settings/$name.yml")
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

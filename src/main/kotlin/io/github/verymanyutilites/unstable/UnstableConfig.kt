package io.github.verymanyutilites.unstable

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys

/** 分割徽章 / 不稳定金属模块配置。 */
object UnstableConfig {

    data class UnstableSettings(
        val expiryTicks: Int,
        val blastRadius: Double,
        val blastDamage: Double,
        val dungeonSigilChance: Double,
        val witherSigilChance: Double,
        val sigilUses: Int,
        val ritualLightThreshold: Int,
        val midnightWindow: Int,
        val curseChancePerSigil: Double,
        val pseudoKillRequired: Int,
    )

    val settings: UnstableSettings by lazy {
        val section = runCatching { ConfigSection.fromSettings(VmuKeys.UNSTABLE) }
            .getOrElse { error ->
                VeryManyUtilitesAddon.instance.logger.warning(
                    "读取配置 unstable.yml 失败，将使用内置默认值: ${error.message}"
                )
                ConfigSection.fromResource(VeryManyUtilitesAddon.instance, "settings/unstable.yml")
                    ?: error("Missing bundled settings/unstable.yml")
            }
        UnstableSettings(
            expiryTicks = section.get("expiry-ticks", ConfigAdapter.INTEGER, 200).coerceIn(20, 12000),
            blastRadius = section.get("blast-radius", ConfigAdapter.DOUBLE, 3.0).coerceIn(0.5, 16.0),
            blastDamage = section.get("blast-damage", ConfigAdapter.DOUBLE, 32767.0).coerceIn(1.0, 1.0e9),
            dungeonSigilChance = section.get("dungeon-sigil-chance", ConfigAdapter.DOUBLE, 0.08).coerceIn(0.0, 1.0),
            witherSigilChance = section.get("wither-sigil-chance", ConfigAdapter.DOUBLE, 0.05).coerceIn(0.0, 1.0),
            sigilUses = section.get("sigil-uses", ConfigAdapter.INTEGER, 256).coerceIn(1, 100000),
            ritualLightThreshold = section.get("ritual-light-threshold", ConfigAdapter.INTEGER, 7).coerceIn(0, 15),
            midnightWindow = section.get("midnight-window", ConfigAdapter.INTEGER, 1200).coerceIn(60, 6000),
            curseChancePerSigil = section.get("curse-chance-per-sigil", ConfigAdapter.DOUBLE, 0.25).coerceIn(0.0, 1.0),
            pseudoKillRequired = section.get("pseudo-kill-required", ConfigAdapter.INTEGER, 100).coerceIn(1, 1000),
        )
    }
}

package io.github.verymanyutilites.torch

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys

/**
 * 卓越火炬的配置（`settings/magnum_torch.yml`）。
 *
 * 与 [io.github.verymanyutilites.VmuConfig] 一样，首次读取后缓存，修改后需重启（或重载插件）生效。
 */
internal object MagnumTorchConfig {

    /** 禁刷范围的几何形状。 */
    enum class Shape {
        /** 椭球：水平半径 [Settings.horizontalRadius]、垂直半径 [Settings.verticalRadius]（ExU 1.7.10）。 */
        ELLIPSOID,

        /** 圆柱：水平圆形截面、上下高度各 [Settings.verticalRadius]。 */
        CYLINDER,

        /** 长方体：三个轴各自按半径限定（ExU 1.7.10 某些版本/整合包的配置风格）。 */
        CUBOID,
    }

    data class Settings(
        /** 水平半径（格）。 */
        val horizontalRadius: Double,
        /** 垂直半径（格）。 */
        val verticalRadius: Double,
        /** 作用区域形状。 */
        val shape: Shape,
        /** 命中时是否调用 `PreCreatureSpawnEvent#setShouldAbortSpawn(true)` 提前结束该区块本轮刷怪尝试。 */
        val abortChunkSpawn: Boolean,
        /** 空手右键时是否用粒子显示边界。 */
        val boundaryParticle: Boolean,
        /** 是否在控制台输出被拦截的自然刷怪（调试用）。 */
        val debug: Boolean,
    )

    val settings: Settings by lazy {
        val section = settingsSection()
        Settings(
            horizontalRadius = section.get("horizontal-radius", ConfigAdapter.DOUBLE, 64.0).coerceIn(1.0, 256.0),
            verticalRadius = section.get("vertical-radius", ConfigAdapter.DOUBLE, 32.0).coerceIn(1.0, 256.0),
            shape = runCatching {
                Shape.valueOf(section.get("shape", ConfigAdapter.STRING, "ellipsoid").uppercase())
            }.getOrDefault(Shape.ELLIPSOID),
            abortChunkSpawn = section.get("abort-chunk-spawn", ConfigAdapter.BOOLEAN, true),
            boundaryParticle = section.get("boundary-particle", ConfigAdapter.BOOLEAN, true),
            debug = section.get("debug", ConfigAdapter.BOOLEAN, false),
        )
    }

    private fun settingsSection(): ConfigSection =
        runCatching { ConfigSection.fromSettings(VmuKeys.MAGNUM_TORCH) }.getOrElse { error ->
            VeryManyUtilitesAddon.instance.logger.warning(
                "读取配置 magnum_torch.yml 失败，将使用内置默认值: ${error.message}"
            )
            ConfigSection.fromResource(VeryManyUtilitesAddon.instance, "settings/magnum_torch.yml")
                ?: error("Missing bundled settings/magnum_torch.yml")
        }
}

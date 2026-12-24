package io.github.verymanyutilities.torch

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 卓越火炬的配置（`settings/magnum_torch.yml`）。
 *
 * 与 [io.github.verymanyutilities.VmuConfig] 一样，首次读取后缓存，修改后需重启（或重载插件）生效。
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
    )

    val settings: Settings by lazy {
        val section = settingsSection()
        Settings(
            horizontalRadius = section.get("horizontal-radius", ConfigAdapter.DOUBLE, 64.0).coerceIn(1.0, 256.0),
            verticalRadius = section.get("vertical-radius", ConfigAdapter.DOUBLE, 32.0).coerceIn(1.0, 256.0),
            shape = runCatching {
                Shape.valueOf(section.get("shape", ConfigAdapter.STRING, "ellipsoid").uppercase())
            }.getOrDefault(Shape.ELLIPSOID),
        )
    }

    private fun settingsSection(): ConfigSection =
        loadSettingsSection(VmuKeys.MAGNUM_TORCH, "magnum_torch")
            ?: error("Missing bundled settings/magnum_torch.yml")
}

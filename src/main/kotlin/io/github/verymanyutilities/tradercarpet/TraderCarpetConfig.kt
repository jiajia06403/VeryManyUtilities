package io.github.verymanyutilities.tradercarpet

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 商人地毯模块配置（`settings/trader_carpet.yml`）。
 *
 * 读取顺序：Rebar 设置文件 → 内置资源文件 → 代码内置默认值。
 */
object TraderCarpetConfig {

    data class TraderCarpetSettings(
        /** 搜索附近商人地毯的半径（区块数；实际格数 = chunkRange × 16）。 */
        val chunkRange: Int,
        /** 陷阱地毯是否击杀被传送来的商人。 */
        val killOnTrapped: Boolean,
    ) {
        val radiusBlocks: Double get() = chunkRange * 16.0
    }

    private const val DEFAULT_CHUNK_RANGE = 6
    private const val DEFAULT_KILL_ON_TRAPPED = true

    private val section: ConfigSection? by lazy {
        loadSettingsSection(VmuKeys.TRADER_CARPET_SETTINGS, "trader_carpet")
    }

    val settings: TraderCarpetSettings by lazy {
        val s = section
        TraderCarpetSettings(
            chunkRange = (s?.get("chunk-range", ConfigAdapter.INTEGER, DEFAULT_CHUNK_RANGE)
                ?: DEFAULT_CHUNK_RANGE).coerceIn(1, 64),
            killOnTrapped = s?.get("kill-on-trapped", ConfigAdapter.BOOLEAN, DEFAULT_KILL_ON_TRAPPED)
                ?: DEFAULT_KILL_ON_TRAPPED,
        )
    }
}

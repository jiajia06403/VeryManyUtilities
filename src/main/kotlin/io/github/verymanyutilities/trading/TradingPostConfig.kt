package io.github.verymanyutilities.trading

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.loadSettingsSection

/**
 * 贸易站配置（`settings/trading_post.yml`）。
 *
 * 与其它模块一致：首次读取后缓存，修改后需重启（或重载插件）生效。
 */
internal object TradingPostConfig {

    data class Settings(
        /** 以贸易站方块为中心、扫描可交易村民的半径（格）。 */
        val radius: Double,
        /** 最多同时展示的村民数量（按距离由近到远取）。 */
        val maxVillagers: Int,
        /** 打开中的界面自动同步村民 / 价格变化的间隔（tick）。 */
        val refreshIntervalTicks: Int,
    )

    val settings: Settings by lazy {
        val section = loadSettingsSection(VmuKeys.TRADING_POST, "trading_post")
        Settings(
            radius = (section?.get("radius", ConfigAdapter.DOUBLE, 16.0) ?: 16.0).coerceIn(1.0, 64.0),
            maxVillagers = (section?.get("max-villagers", ConfigAdapter.INTEGER, 32) ?: 32).coerceIn(1, 512),
            refreshIntervalTicks = (section?.get("refresh-interval-ticks", ConfigAdapter.INTEGER, 10) ?: 10).coerceIn(1, 200),
        )
    }
}

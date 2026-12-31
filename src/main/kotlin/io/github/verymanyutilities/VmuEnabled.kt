package io.github.verymanyutilities

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import org.bukkit.NamespacedKey
import java.util.Locale

/**
 * 集中物品开关：读取 `plugins/Rebar/settings/verymanyutilities/enabled.yml`。
 *
 * 配置键与 [VmuKeys] 中物品注册 key 的 key 部分一致（如 `angel_block`、`spike_creative`），
 * 压缩方块按材料合并为 4 组、商人地毯按普通 / 陷阱合并为 2 组。
 * 未列出的键默认启用；无效键会在启动时告警并忽略；修改后需重启服务端生效。
 */
object VmuEnabled {

    private const val NAME = "enabled"
    private val configKey: NamespacedKey by lazy {
        NamespacedKey(VeryManyUtilitiesAddon.instance, NAME)
    }
    private val namespace: String by lazy {
        VeryManyUtilitiesAddon.instance.name.lowercase(Locale.ROOT)
    }

    private var disabled: Set<String> = emptySet()

    fun initialize() {
        val plugin = VeryManyUtilitiesAddon.instance
        val section = loadSettingsSection(configKey, NAME)
        if (section == null) {
            plugin.logger.warning("集中开关配置 $NAME.yml 不可用，所有物品按启用处理")
            disabled = emptySet()
            return
        }
        // 以 jar 内置 enabled.yml 的键集合为准校验运行目录配置，新增默认项自动生效，无效键告警。
        val validKeys = runCatching { ConfigSection.fromResource(plugin, "settings/$NAME.yml")?.keys }
            .onFailure { plugin.logger.warning("读取内置 $NAME.yml 失败，跳过开关键校验: ${it.message}") }
            .getOrNull().orEmpty()
        val unknown = section.keys.filter { it !in validKeys }
        if (unknown.isNotEmpty()) {
            plugin.logger.warning("集中开关配置 $NAME.yml 存在无效键（已忽略）: ${unknown.sorted().joinToString(", ")}")
        }
        val knownKeys = if (validKeys.isEmpty()) section.keys else section.keys.filter { it in validKeys }
        disabled = knownKeys.filter { key -> !section.get(key, ConfigAdapter.BOOLEAN, true) }.toSet()
        if (disabled.isNotEmpty()) {
            plugin.logger.info("已禁用 ${disabled.size} 个物品: ${disabled.sorted().joinToString(", ")}")
        }
    }

    /** 非本插件的 key 不受此配置影响。 */
    fun isEnabled(key: NamespacedKey): Boolean =
        key.namespace != namespace || key.key !in disabled
}

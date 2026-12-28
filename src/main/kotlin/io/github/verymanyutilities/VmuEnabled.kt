package io.github.verymanyutilities

import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import org.bukkit.NamespacedKey
import java.util.Locale

/**
 * 集中物品开关：读取 `plugins/Rebar/settings/verymanyutilities/enabled.yml`。
 *
 * 配置键与 [VmuKeys] 中物品注册 key 的 key 部分一致（如 `angel_block`、`spike_creative`）。
 * 未列出的键默认启用；修改后需重启服务端生效。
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
        val section = loadSettingsSection(configKey, NAME)
        if (section == null) {
            VeryManyUtilitiesAddon.instance.logger.warning("集中开关配置 $NAME.yml 不可用，所有物品按启用处理")
            disabled = emptySet()
            return
        }
        disabled = section.keys.filter { key -> !section.get(key, ConfigAdapter.BOOLEAN, true) }.toSet()
        if (disabled.isNotEmpty()) {
            VeryManyUtilitiesAddon.instance.logger.info("已禁用 ${disabled.size} 个物品: ${disabled.sorted().joinToString(", ")}")
        }
    }

    /** 非本插件的 key 不受此配置影响。 */
    fun isEnabled(key: NamespacedKey): Boolean =
        key.namespace != namespace || key.key !in disabled
}

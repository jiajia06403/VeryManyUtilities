package io.github.verymanyutilites.cursed

import io.github.pylonmc.rebar.config.ConfigSection
import io.github.pylonmc.rebar.config.adapter.ConfigAdapter
import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import java.util.Locale

/**
 * 诅咒之土模块自己的配置（不改共享的 [io.github.verymanyutilites.VmuConfig]）。
 *
 * 读取顺序：Rebar 设置文件 `settings/cursed_earth.yml` → 内置资源文件 → 代码内置默认值。
 * 任一配置项缺失或非法时回退到该配置项的默认值。
 */
object CursedEarthConfig {

    data class CursedEarthSettings(
        /** 刷怪周期（tick）。 */
        val intervalTicks: Long,
        /** 每个周期最多随机挑选多少个方块尝试刷怪。 */
        val maxBlocksPerCycle: Int,
        /** 每个被选中方块每周期最多尝试生成几次。 */
        val attemptsPerBlock: Int,
        /** 玩家激活半径（格）。 */
        val activationRadius: Double,
        /** 敌对生物上限统计半径（格）。 */
        val mobCapRadius: Double,
        /** 统计半径内允许的敌对生物数量上限。 */
        val mobCap: Int,
        /** 可生成的生物类型。 */
        val mobs: List<EntityType>,
    )

    private const val DEFAULT_INTERVAL_TICKS = 20
    private const val DEFAULT_MAX_BLOCKS_PER_CYCLE = 8
    private const val DEFAULT_ATTEMPTS_PER_BLOCK = 1
    private const val DEFAULT_ACTIVATION_RADIUS = 32.0
    private const val DEFAULT_MOB_CAP_RADIUS = 64.0
    private const val DEFAULT_MOB_CAP = 32

    private val defaultMobNames = listOf("ZOMBIE", "SKELETON", "CREEPER", "SPIDER", "WITCH")

    /** 配置段；两次回退都失败时为 null，此时全部使用代码内置默认值。 */
    private val section: ConfigSection? by lazy { loadSection() }

    val settings: CursedEarthSettings by lazy {
        val s = section
        CursedEarthSettings(
            intervalTicks = (s?.get("interval-ticks", ConfigAdapter.INTEGER, DEFAULT_INTERVAL_TICKS)
                ?: DEFAULT_INTERVAL_TICKS).toLong().coerceIn(1L, 600L),
            maxBlocksPerCycle = (s?.get("max-blocks-per-cycle", ConfigAdapter.INTEGER, DEFAULT_MAX_BLOCKS_PER_CYCLE)
                ?: DEFAULT_MAX_BLOCKS_PER_CYCLE).coerceIn(1, 64),
            attemptsPerBlock = (s?.get("attempts-per-block", ConfigAdapter.INTEGER, DEFAULT_ATTEMPTS_PER_BLOCK)
                ?: DEFAULT_ATTEMPTS_PER_BLOCK).coerceIn(1, 8),
            activationRadius = (s?.get("activation-radius", ConfigAdapter.DOUBLE, DEFAULT_ACTIVATION_RADIUS)
                ?: DEFAULT_ACTIVATION_RADIUS).coerceIn(1.0, 128.0),
            mobCapRadius = (s?.get("mob-cap-radius", ConfigAdapter.DOUBLE, DEFAULT_MOB_CAP_RADIUS)
                ?: DEFAULT_MOB_CAP_RADIUS).coerceIn(8.0, 256.0),
            mobCap = (s?.get("mob-cap", ConfigAdapter.INTEGER, DEFAULT_MOB_CAP)
                ?: DEFAULT_MOB_CAP).coerceIn(1, 500),
            mobs = parseMobs(
                s?.get("mobs", ConfigAdapter.LIST.from(ConfigAdapter.STRING), defaultMobNames)
                    ?: defaultMobNames
            ),
        )
    }

    private fun loadSection(): ConfigSection? {
        val plugin = VeryManyUtilitesAddon.instance
        return runCatching { ConfigSection.fromSettings(VmuKeys.CURSED_EARTH) }
            .recoverCatching { error ->
                plugin.logger.warning(
                    "读取配置 cursed_earth.yml 失败，将回退到内置默认配置: ${error.message}"
                )
                runCatching {
                    ConfigSection.fromResource(plugin, "settings/cursed_earth.yml")
                }.getOrNull() ?: throw error
            }
            .onFailure { error ->
                plugin.logger.warning(
                    "内置配置 cursed_earth.yml 也不可用，将使用代码内置默认值: ${error.message}"
                )
            }
            .getOrNull()
    }

    /** 解析实体类型列表；无法识别或非生物实体的条目会被忽略。 */
    private fun parseMobs(names: List<String>): List<EntityType> {
        val logger = VeryManyUtilitesAddon.instance.logger
        val result = LinkedHashSet<EntityType>()
        for (raw in names) {
            val type = parseEntityType(raw)
            if (type == null) {
                logger.warning("忽略无法识别的诅咒之土生物类型: '$raw'")
                continue
            }
            val clazz = type.entityClass
            if (clazz == null || !LivingEntity::class.java.isAssignableFrom(clazz)) {
                logger.warning("忽略非生物实体类型: '$raw'")
                continue
            }
            result.add(type)
        }
        if (result.isEmpty()) {
            logger.warning("cursed_earth.yml 的 mobs 列表中没有有效生物，将使用默认列表: $defaultMobNames")
            defaultMobNames.mapNotNullTo(result) { parseEntityType(it) }
        }
        return result.toList()
    }

    /** 支持 `ZOMBIE` 这类枚举名，也支持 `minecraft:zombie` 这类命名空间 ID。 */
    private fun parseEntityType(raw: String): EntityType? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        val key = if (':' in lower) NamespacedKey.fromString(lower) else NamespacedKey.minecraft(lower)
        if (key != null) {
            val fromRegistry = runCatching { Registry.ENTITY_TYPE.get(key) }.getOrNull()
            if (fromRegistry != null) return fromRegistry
        }
        return runCatching { EntityType.valueOf(trimmed.uppercase(Locale.ROOT)) }.getOrNull()
    }
}

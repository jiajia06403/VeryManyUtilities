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
        /** 主周期（tick）：刷怪、蔓延、光照转化检查都按这个间隔执行。 */
        val intervalTicks: Long,
        /** 每个周期最多随机挑选多少个方块尝试刷怪。 */
        val maxBlocksPerCycle: Int,
        /** 每个被选中方块每周期最多尝试生成几组生物。 */
        val attemptsPerBlock: Int,
        /** 敌对生物上限统计半径（格）。 */
        val mobCapRadius: Double,
        /** 统计半径内允许的敌对生物数量上限。 */
        val mobCap: Int,
        /** 上方亮度大于该值即视为处于光照环境（0..15，原版 ExU 为 7）。 */
        val lightThreshold: Int,
        /** 持续处于光照下多少 tick 后变回普通泥土。 */
        val lightConversionTicks: Int,
        /** 光照转化过程中对站在其上方生物造成的伤害。 */
        val lightDamage: Double,
        /** 光照转化过程中每个周期的点燃几率（0..1）。 */
        val fireChance: Double,
        /** 黑暗中每个方块每周期的蔓延几率（0..1）。 */
        val spreadChance: Double,
        /** 每个周期最多执行多少次蔓延。 */
        val maxSpreadsPerCycle: Int,
        /** 是否按当前维度与群系的自然刷怪设定生成生物。 */
        val useBiomeSpawns: Boolean,
        /** 无法读取群系刷怪设定时的回退生物列表（也可在关闭群系刷怪时使用）。 */
        val fallbackMobs: List<EntityType>,
    )

    private const val DEFAULT_INTERVAL_TICKS = 10
    private const val DEFAULT_MAX_BLOCKS_PER_CYCLE = 32
    private const val DEFAULT_ATTEMPTS_PER_BLOCK = 1
    private const val DEFAULT_MOB_CAP_RADIUS = 64.0
    private const val DEFAULT_MOB_CAP = 32
    private const val DEFAULT_LIGHT_THRESHOLD = 7
    private const val DEFAULT_LIGHT_CONVERSION_TICKS = 20
    private const val DEFAULT_LIGHT_DAMAGE = 2.0
    private const val DEFAULT_FIRE_CHANCE = 0.25
    private const val DEFAULT_SPREAD_CHANCE = 0.25
    private const val DEFAULT_MAX_SPREADS_PER_CYCLE = 16
    private const val DEFAULT_USE_BIOME_SPAWNS = true

    private val defaultMobNames = listOf("ZOMBIE", "SKELETON", "CREEPER", "SPIDER", "WITCH")

    /** 配置段；两次回退都失败时为 null，此时全部使用代码内置默认值。 */
    private val section: ConfigSection? by lazy { loadSection() }

    val settings: CursedEarthSettings by lazy {
        val s = section
        CursedEarthSettings(
            intervalTicks = (s?.get("interval-ticks", ConfigAdapter.INTEGER, DEFAULT_INTERVAL_TICKS)
                ?: DEFAULT_INTERVAL_TICKS).toLong().coerceIn(1L, 600L),
            maxBlocksPerCycle = (s?.get("max-blocks-per-cycle", ConfigAdapter.INTEGER, DEFAULT_MAX_BLOCKS_PER_CYCLE)
                ?: DEFAULT_MAX_BLOCKS_PER_CYCLE).coerceIn(1, 512),
            attemptsPerBlock = (s?.get("attempts-per-block", ConfigAdapter.INTEGER, DEFAULT_ATTEMPTS_PER_BLOCK)
                ?: DEFAULT_ATTEMPTS_PER_BLOCK).coerceIn(1, 16),
            mobCapRadius = (s?.get("mob-cap-radius", ConfigAdapter.DOUBLE, DEFAULT_MOB_CAP_RADIUS)
                ?: DEFAULT_MOB_CAP_RADIUS).coerceIn(8.0, 256.0),
            mobCap = (s?.get("mob-cap", ConfigAdapter.INTEGER, DEFAULT_MOB_CAP)
                ?: DEFAULT_MOB_CAP).coerceIn(1, 1000),
            lightThreshold = (s?.get("light-threshold", ConfigAdapter.INTEGER, DEFAULT_LIGHT_THRESHOLD)
                ?: DEFAULT_LIGHT_THRESHOLD).coerceIn(0, 15),
            lightConversionTicks = (s?.get("light-conversion-ticks", ConfigAdapter.INTEGER, DEFAULT_LIGHT_CONVERSION_TICKS)
                ?: DEFAULT_LIGHT_CONVERSION_TICKS).coerceIn(1, 600),
            lightDamage = (s?.get("light-damage", ConfigAdapter.DOUBLE, DEFAULT_LIGHT_DAMAGE)
                ?: DEFAULT_LIGHT_DAMAGE).coerceIn(0.0, 100.0),
            fireChance = (s?.get("fire-chance", ConfigAdapter.DOUBLE, DEFAULT_FIRE_CHANCE)
                ?: DEFAULT_FIRE_CHANCE).coerceIn(0.0, 1.0),
            spreadChance = (s?.get("spread-chance", ConfigAdapter.DOUBLE, DEFAULT_SPREAD_CHANCE)
                ?: DEFAULT_SPREAD_CHANCE).coerceIn(0.0, 1.0),
            maxSpreadsPerCycle = (s?.get("max-spreads-per-cycle", ConfigAdapter.INTEGER, DEFAULT_MAX_SPREADS_PER_CYCLE)
                ?: DEFAULT_MAX_SPREADS_PER_CYCLE).coerceIn(1, 256),
            useBiomeSpawns = (s?.get("use-biome-spawns", ConfigAdapter.BOOLEAN, DEFAULT_USE_BIOME_SPAWNS)
                ?: DEFAULT_USE_BIOME_SPAWNS),
            fallbackMobs = parseMobs(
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

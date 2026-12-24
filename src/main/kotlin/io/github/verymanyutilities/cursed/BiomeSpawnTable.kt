package io.github.verymanyutilities.cursed

import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.World
import org.bukkit.block.Biome
import org.bukkit.entity.EntityType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** 群系刷怪表中的一条加权条目：生物类型、权重与每组数量范围。 */
internal data class BiomeMobEntry(
    val type: EntityType,
    val weight: Int,
    val minCount: Int,
    val maxCount: Int,
)

/**
 * 读取当前维度 + 群系的自然刷怪设定（`NATURAL_MOB_SPAWNS` 环境属性）。
 *
 * Paper 26.3 将群系刷怪表迁移到了环境属性系统，Bukkit API 没有暴露；
 * 这里沿用项目里消音器的做法，通过反射访问 Mojang 映射的服务端类。
 * 反射失败或服务端读取异常时返回 `null` 并只警告一次，由 [CursedEarthManager] 回退到配置列表。
 * 空列表仅表示该群系确实没有敌对生物，不会被显式异常路径产生，也不会被异常路径缓存。
 */
internal object BiomeSpawnTable {

    private data class CacheKey(val worldId: UUID, val biomeKey: String)

    private val cache = ConcurrentHashMap<CacheKey, List<BiomeMobEntry>>()
    private val warned = AtomicBoolean(false)

    fun clear() {
        cache.clear()
    }

    /**
     * 返回该位置的群系刷怪表；反射失败或服务端返回异常时返回 null（调用方回退到配置列表，且不缓存）。
     * 空列表表示该群系确实没有敌对生物。
     */
    fun resolve(world: World, biome: Biome, x: Int, y: Int, z: Int): List<BiomeMobEntry>? {
        val key = CacheKey(world.uid, biome.key.toString())
        cache[key]?.let { return it }
        val entries = try {
            readFromServer(world, x, y, z)
        } catch (error: Throwable) {
            warnOnce(error.message ?: error.javaClass.simpleName)
            return null
        }
        if (entries == null) {
            warnOnce("服务端未返回有效的群系刷怪设定")
            return null
        }
        cache[key] = entries
        return entries
    }

    private fun warnOnce(reason: String) {
        if (warned.compareAndSet(false, true)) {
            VeryManyUtilitiesAddon.instance.logger.warning(
                "读取群系刷怪设定失败，将回退到 cursed_earth.yml 的 mobs 列表: $reason"
            )
        }
    }

    /** 返回 null 表示读取异常（调用方回退配置）；返回空列表表示该群系确实没有敌对生物。 */
    private fun readFromServer(world: World, x: Int, y: Int, z: Int): List<BiomeMobEntry>? {
        // CraftWorld#getHandle -> ServerLevel
        val handle = world.javaClass.getMethod("getHandle").invoke(world)
        // ServerLevel#environmentAttributes -> EnvironmentAttributeSystem
        val attributes = handle.javaClass.getMethod("environmentAttributes").invoke(handle)

        val blockPosClass = Class.forName("net.minecraft.core.BlockPos")
        val blockPos = blockPosClass.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .newInstance(x, y, z)

        val attributeClass = Class.forName("net.minecraft.world.attribute.EnvironmentAttribute")
        val attribute = Class.forName("net.minecraft.world.attribute.EnvironmentAttributes")
            .getField("NATURAL_MOB_SPAWNS")
            .get(null)
        val readerClass = Class.forName("net.minecraft.world.attribute.EnvironmentAttributeReader")
        val mobSpawnSettings = readerClass
            .getMethod("getValue", attributeClass, blockPosClass)
            .invoke(attributes, attribute, blockPos)
            ?: return null

        val categoryClass = Class.forName("net.minecraft.world.entity.MobCategory")
        val monsterCategory = categoryClass.getField("MONSTER").get(null)
        val weightedList = mobSpawnSettings.javaClass
            .getMethod("getMobsToSpawn", categoryClass)
            .invoke(mobSpawnSettings, monsterCategory)
            ?: return null
        val weighted = weightedList.javaClass.getMethod("unwrap").invoke(weightedList) as? List<*>
            ?: return null
        // 空列表是服务端给出的有效结果（例如蘑菇岛确实没有敌对生物），应被缓存并保持为空。
        if (weighted.isEmpty()) return emptyList()

        val weightedClass = Class.forName("net.minecraft.util.random.Weighted")
        val valueMethod = weightedClass.getMethod("value")
        val weightMethod = weightedClass.getMethod("weight")
        val intProviderClass = Class.forName("net.minecraft.util.valueproviders.IntProvider")
        val minMethod = intProviderClass.getMethod("minInclusive")
        val maxMethod = intProviderClass.getMethod("maxInclusive")
        val nmsEntityTypeClass = Class.forName("net.minecraft.world.entity.EntityType")
        val getKeyMethod = nmsEntityTypeClass.getMethod("getKey", nmsEntityTypeClass)

        val merged = LinkedHashMap<EntityType, BiomeMobEntry>()
        for (entry in weighted) {
            if (entry == null) continue
            val weight = weightMethod.invoke(entry) as? Int ?: continue
            if (weight <= 0) continue
            val spawnerData = valueMethod.invoke(entry) ?: continue
            val nmsType = spawnerData.javaClass.getMethod("type").invoke(spawnerData) ?: continue
            val identifier = getKeyMethod.invoke(null, nmsType)?.toString() ?: continue
            val namespacedKey = NamespacedKey.fromString(identifier) ?: continue
            val bukkitType = Registry.ENTITY_TYPE.get(namespacedKey) ?: continue
            if (!bukkitType.isSpawnable) continue
            val clazz = bukkitType.entityClass ?: continue
            if (!org.bukkit.entity.LivingEntity::class.java.isAssignableFrom(clazz)) continue

            val countProvider = spawnerData.javaClass.getMethod("count").invoke(spawnerData) ?: continue
            val min = (minMethod.invoke(countProvider) as? Int ?: 1).coerceAtLeast(1)
            val max = (maxMethod.invoke(countProvider) as? Int ?: min).coerceAtLeast(min)

            val existing = merged[bukkitType]
            merged[bukkitType] = if (existing == null) {
                BiomeMobEntry(bukkitType, weight, min, max)
            } else {
                existing.copy(
                    weight = existing.weight + weight,
                    minCount = minOf(existing.minCount, min),
                    maxCount = maxOf(existing.maxCount, max),
                )
            }
        }
        // 服务端给出了非空刷怪表却一条都没解析出来，视为读取异常而非“该群系无怪”。
        if (merged.isEmpty()) return null
        return merged.values.toList()
    }
}

package io.github.verymanyutilities.cursed

import com.destroystokyo.paper.event.server.ServerTickEndEvent
import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.block.context.BlockBreakContext
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Bukkit
import org.bukkit.Difficulty
import org.bukkit.GameMode
import org.bukkit.GameRules
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.util.BoundingBox
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.Enemy
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.entity.CreatureSpawnEvent
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 诅咒之土管理器（复古 ExU）。
 *
 * - 黑暗（上方亮度不高于 [CursedEarthConfig.CursedEarthSettings.lightThreshold]）：
 *   - 无视玩家是否在附近，直接在方块上方生成生物；生成列表来自当前维度 + 群系的自然刷怪设定
 *     （反射读取 `NATURAL_MOB_SPAWNS`），不走原版自然刷怪条件，因此也无视光照/卓越火把禁刷范围；
 *   - 自动向周围的普通泥土与草方块蔓延（按原版随机刻抽样，每次随机刻按 `spread-chance` 判定），
 *     且蔓延目标上方必须保持空旷。
 * - 覆盖（上方有完整实心方块或液体）：与原版草方块一致，随机刻时退化回普通泥土。
 * - 光照（阳光/火把/其他光源）：
 *   - 停止刷怪并开始退化：对站在其上方的生物造成伤害、有几率在其上方点燃火焰，持续一段时间后变回普通泥土；
 *   - 火焰本身是光源，会继续照亮周边诅咒之土，加速整片区域消失。
 * - 无法被活塞 / 粘性活塞推动（Rebar 全局保护 + 本类的显式兜底监听）。
 */
object CursedEarthManager : Listener {

    /** 已加载诅咒之土的坐标（[worldId] 使用世界 UID，避免持有 World 引用导致泄漏）。 */
    private data class CursedBlockPoint(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    private val blocks = ConcurrentHashMap.newKeySet<CursedBlockPoint>()

    /** 16×16×16 分段坐标（[worldId] 同 [CursedBlockPoint]）。 */
    private data class SectionKey(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    /** 每个含已加载诅咒之土的分段 → 分段内全部诅咒之土坐标，随机刻按分段随机抽样。 */
    private val sections = ConcurrentHashMap<SectionKey, MutableSet<CursedBlockPoint>>()

    /**
     * 每个处于光照下的诅咒之土首次进入光照的世界刻（用于计算退化时间，与抽样频率无关）。
     * 统一使用 `world.gameTime`（总游戏刻）；`world.fullTime` 在 Paper 26.3 是昼夜时钟，关闭昼夜循环会冻结。
     */
    private val lightProgress = ConcurrentHashMap<CursedBlockPoint, Long>()

    /** 每个方块下一次允许刷怪的世界刻（刷怪后进入冷却，避免单块高频刷怪）。 */
    private val spawnCooldownUntil = ConcurrentHashMap<CursedBlockPoint, Long>()

    private val random = Random.Default

    private var task: BukkitTask? = null

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        // 幂等：重复初始化（例如插件重载）时取消旧任务并重新登记监听器。
        task?.cancel()
        task = null
        blocks.clear()
        sections.clear()
        lightProgress.clear()
        spawnCooldownUntil.clear()
        BiomeSpawnTable.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 补登记：插件重载时世界中可能已经有加载好的诅咒之土，不会再触发加载事件。
        runCatching {
            BlockStorage.getByType(CursedEarthBlock::class.java).forEach { register(it.block) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的诅咒之土失败: ${error.message}")
        }

        val interval = CursedEarthConfig.INTERVAL_TICKS
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick(plugin) }, interval, interval)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        blocks.clear()
        sections.clear()
        lightProgress.clear()
        spawnCooldownUntil.clear()
        BiomeSpawnTable.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (event.rebarBlock is CursedEarthBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (event.rebarBlock is CursedEarthBlock) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is CursedEarthBlock) unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is CursedEarthBlock) unregister(event.block)
    }

    // ---- 活塞保护（Rebar 已全局拦截，这里显式兜底）----

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onPistonExtend(event: BlockPistonExtendEvent) {
        if (event.blocks.any { BlockStorage.get(it) is CursedEarthBlock }) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    fun onPistonRetract(event: BlockPistonRetractEvent) {
        if (event.blocks.any { BlockStorage.get(it) is CursedEarthBlock }) {
            event.isCancelled = true
        }
    }

    private fun register(block: Block) {
        val point = CursedBlockPoint(block.world.uid, block.x, block.y, block.z)
        blocks.add(point)
        sections.computeIfAbsent(sectionKeyOf(point)) { ConcurrentHashMap.newKeySet() }.add(point)
    }

    private fun unregister(block: Block) {
        unregisterPoint(CursedBlockPoint(block.world.uid, block.x, block.y, block.z))
    }

    private fun unregisterPoint(point: CursedBlockPoint) {
        blocks.remove(point)
        lightProgress.remove(point)
        spawnCooldownUntil.remove(point)
        val key = sectionKeyOf(point)
        sections.computeIfPresent(key) { _, members ->
            members.remove(point)
            if (members.isEmpty()) null else members
        }
    }

    private fun sectionKeyOf(point: CursedBlockPoint) = SectionKey(
        point.worldId,
        point.x shr 4,
        point.y shr 4,
        point.z shr 4,
    )

    // ---- 周期逻辑 ----

    private fun tick(plugin: VeryManyUtilitiesAddon) {
        if (!plugin.isEnabled) return
        if (blocks.isEmpty()) return
        val settings = CursedEarthConfig.settings

        // 每周期有界抽样，避免诅咒之土扩散到数千块后全量遍历导致卡顿。
        val snapshot = blocks.toList()
        val scanLimit = maxOf(CursedEarthConfig.MAX_BLOCKS_PER_CYCLE * 8, 128)
        val sample = if (snapshot.size > scanLimit) snapshot.shuffled(random).take(scanLimit) else snapshot
        val spawnCandidates = ArrayList<CursedBlockPoint>()
        val enemyCounts = HashMap<UUID, Int>()

        for (point in sample) {
            val world = Bukkit.getWorld(point.worldId) ?: continue
            if (!world.isChunkLoaded(point.x shr 4, point.z shr 4)) continue

            val block = world.getBlockAt(point.x, point.y, point.z)
            if (BlockStorage.get(block) !is CursedEarthBlock) {
                unregisterPoint(point)
                continue
            }

            val above = block.getRelative(BlockFace.UP)
            val light = above.getLightLevel().toInt()

            if (light > settings.lightThreshold) {
                // 光照下：停止刷怪、开始退化并造成危险。
                handleLightExposure(world, block, above, point, settings)
            } else {
                lightProgress.remove(point)
                val cooldownUntil = spawnCooldownUntil[point]
                if (cooldownUntil == null || world.gameTime >= cooldownUntil) {
                    if (cooldownUntil != null) spawnCooldownUntil.remove(point)
                    spawnCandidates.add(point)
                }
            }
        }

        if (spawnCandidates.isEmpty()) return
        val selected = spawnCandidates.shuffled(random).take(CursedEarthConfig.MAX_BLOCKS_PER_CYCLE)
        var groupsLeft = CursedEarthConfig.MAX_SPAWN_GROUPS_PER_CYCLE
        for (point in selected) {
            if (groupsLeft <= 0) break
            if (trySpawnAt(point, settings, enemyCounts)) {
                groupsLeft--
            }
        }
    }

    // ---- 随机刻（蔓延） ----

    /**
     * 按原版随机刻规则驱动蔓延：每个 16×16×16 分段每 tick 用 `randomTickSpeed` 次有放回抽样
     * 选中随机位置，命中诅咒之土时触发一次随机刻。Paper 没有自定义方块的随机刻钩子，
     * 这里按同样的抽样分布自行抽取；`randomTickSpeed` 为 0 时不蔓延。
     */
    @EventHandler
    fun onServerTickEnd(event: ServerTickEndEvent) {
        if (sections.isEmpty()) return
        val settings = CursedEarthConfig.settings
        var spreadBudget = CursedEarthConfig.MAX_SPREADS_PER_TICK
        for ((section, members) in sections) {
            if (spreadBudget <= 0) break
            val world = Bukkit.getWorld(section.worldId) ?: continue
            if (!world.isChunkLoaded(section.x, section.z)) continue
            val randomTickSpeed = world.getGameRuleValue(GameRules.RANDOM_TICK_SPEED)
            if (randomTickSpeed <= 0) continue
            repeat(randomTickSpeed) {
                if (spreadBudget <= 0) return
                val point = CursedBlockPoint(
                    section.worldId,
                    (section.x shl 4) + random.nextInt(16),
                    (section.y shl 4) + random.nextInt(16),
                    (section.z shl 4) + random.nextInt(16),
                )
                if (point !in members) return@repeat
                if (randomTick(world, point, settings)) {
                    spreadBudget--
                }
            }
        }
    }

    /** 单个诅咒之土的一次随机刻：仍为诅咒之土且处于黑暗中时，按几率尝试蔓延。 */
    private fun randomTick(
        world: World,
        point: CursedBlockPoint,
        settings: CursedEarthConfig.CursedEarthSettings,
    ): Boolean {
        val block = world.getBlockAt(point.x, point.y, point.z)
        if (BlockStorage.get(block) !is CursedEarthBlock) {
            unregisterPoint(point)
            return false
        }
        val above = block.getRelative(BlockFace.UP)
        // 与原版草方块一致：上方被实体方块覆盖（或被液体淹没）时退化回普通泥土。
        if (isCovered(above)) {
            convertToDirt(block)
            return false
        }
        if (above.getLightLevel().toInt() > settings.lightThreshold) return false
        if (random.nextDouble() >= settings.spreadChance) return false
        return trySpread(world, block)
    }

    /**
     * 方块上方是否已被"盖住"（判定标准与原版草方块退化一致）：
     * 上方是不可替换的方块且为完整实心方块（遮挡光照）或液体时视为覆盖；
     * 火把、台阶、玻璃等非完整/透明方块不算覆盖。
     */
    private fun isCovered(above: Block): Boolean {
        if (above.isReplaceable) return false
        return above.isLiquid || above.type.isOccluding
    }

    // ---- 光照退化 ----

    private fun handleLightExposure(
        world: World,
        block: Block,
        above: Block,
        point: CursedBlockPoint,
        settings: CursedEarthConfig.CursedEarthSettings,
    ) {
        // 退化过程中持续造成危险：伤害站在上方的生物，并有几率点燃火焰方块。
        damageEntitiesOnTop(world, block, settings)
        maybeIgnite(world, block, above, settings)

        val firstLitAt = lightProgress.getOrPut(point) { world.gameTime }
        if (world.gameTime - firstLitAt >= settings.lightConversionTicks) {
            lightProgress.remove(point)
            convertToDirt(block)
        }
    }

    private fun damageEntitiesOnTop(
        world: World,
        block: Block,
        settings: CursedEarthConfig.CursedEarthSettings,
    ) {
        if (settings.lightDamage <= 0.0) return
        val center = Location(world, block.x + 0.5, block.y + 1.0, block.z + 0.5)
        val entities = world.getNearbyLivingEntities(center, 1.25, 1.5, 1.25)
        for (entity in entities) {
            if (!isStandingOnBlock(entity, block)) continue
            if (!canBeDamaged(entity)) continue
            val source = DamageSource.builder(DamageType.HOT_FLOOR)
                .withDamageLocation(center)
                .build()
            // 压低无敌帧，保证每个主周期都能造成伤害。
            if (entity.noDamageTicks > DAMAGE_COOLDOWN_TICKS) {
                entity.noDamageTicks = DAMAGE_COOLDOWN_TICKS
            }
            entity.damage(settings.lightDamage, source)
        }
    }

    private fun isStandingOnBlock(entity: LivingEntity, block: Block): Boolean {
        val box = entity.boundingBox
        if (box.minY < block.y + 1.0 - 0.25) return false
        if (box.minY > block.y + 1.0 + 0.5) return false
        return box.maxX > block.x && box.minX < block.x + 1.0 &&
            box.maxZ > block.z && box.minZ < block.z + 1.0
    }

    private fun canBeDamaged(entity: LivingEntity): Boolean {
        if (entity.isDead || !entity.isValid) return false
        if (entity is Player) {
            if (!entity.isOnline) return false
            val mode = entity.gameMode
            if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return false
        }
        return true
    }

    private fun maybeIgnite(
        world: World,
        block: Block,
        above: Block,
        settings: CursedEarthConfig.CursedEarthSettings,
    ) {
        if (settings.fireChance <= 0.0) return
        if (!above.isEmpty || above.isLiquid) return
        if (above.type == Material.FIRE) return
        if (random.nextDouble() >= settings.fireChance) return
        // 火焰方块本身是光源，会继续照亮周围的诅咒之土。
        above.type = Material.FIRE
    }

    private fun convertToDirt(block: Block) {
        val broken = BlockStorage.breakBlock(
            block,
            BlockBreakContext.PluginBreak(
                block = block,
                normallyDrops = false,
                shouldSetToAir = false,
            ),
        )
        if (broken == null) return // 被其它插件阻止时保留诅咒之土，下个周期再试。
        block.type = Material.DIRT
    }

    // ---- 蔓延 ----

    private fun trySpread(world: World, block: Block): Boolean {
        val dx = random.nextInt(3) - 1
        val dy = random.nextInt(3) - 1
        val dz = random.nextInt(3) - 1
        if (dx == 0 && dy == 0 && dz == 0) return false

        val tx = block.x + dx
        val ty = block.y + dy
        val tz = block.z + dz
        if (ty < world.minHeight || ty >= world.maxHeight) return false
        if (!world.isChunkLoaded(tx shr 4, tz shr 4)) return false

        val target = world.getBlockAt(tx, ty, tz)
        // 与文案一致：仅向普通泥土与草方块蔓延。
        if (target.type != Material.DIRT && target.type != Material.GRASS_BLOCK) return false
        if (BlockStorage.isRebarBlock(target)) return false
        // 蔓延目标上方同样需要保持空旷，否则放置后会被覆盖而立即退化。
        if (isCovered(target.getRelative(BlockFace.UP))) return false

        val placed = runCatching {
            BlockStorage.placeBlock(target, VmuKeys.CURSED_EARTH)
        }.getOrNull() ?: return false
        return placed is CursedEarthBlock
    }

    // ---- 黑暗刷怪 ----

    private fun trySpawnAt(
        point: CursedBlockPoint,
        settings: CursedEarthConfig.CursedEarthSettings,
        enemyCounts: MutableMap<UUID, Int>,
    ): Boolean {
        val world = Bukkit.getWorld(point.worldId) ?: return false
        if (world.difficulty == Difficulty.PEACEFUL) return false
        if (!world.getGameRuleValue(GameRules.SPAWN_MOBS)) return false
        if (!world.isChunkLoaded(point.x shr 4, point.z shr 4)) return false

        // 方块仍在且仍是诅咒之土；否则清理陈旧记录。
        val block = world.getBlockAt(point.x, point.y, point.z)
        if (BlockStorage.get(block) !is CursedEarthBlock) {
            unregisterPoint(point)
            return false
        }

        // 上方必须是空气/可替换方块，且不能是液体。
        val above = block.getRelative(BlockFace.UP)
        if (!above.isReplaceable || above.isLiquid) return false
        // 二次确认黑暗中（避免本周期内刚被点亮）。
        if (above.getLightLevel().toInt() > settings.lightThreshold) return false
        // 上方空间已有实体（怪物、玩家等）时不刷怪，避免同一格叠刷。
        if (isSpaceOccupied(world, above)) return false

        val entries = resolveSpawnTable(world, above, settings)
        if (entries.isEmpty()) return false

        val baseLocation = Location(world, point.x + 0.5, point.y + 1.0, point.z + 0.5)
        // 不再检查附近是否有玩家：只要区块已加载且处于黑暗中，无论玩家是否在附近都会刷怪。
        // 同一世界每周期只统计一次敌对生物数量，避免每个候选块重复大半径扫描。
        var enemyCount = enemyCounts.getOrPut(point.worldId) {
            world.getNearbyLivingEntities(baseLocation, CursedEarthConfig.MOB_CAP_RADIUS) { it is Enemy }.size
        }

        var spawnedAny = false
        repeat(CursedEarthConfig.ATTEMPTS_PER_BLOCK) {
            if (enemyCount >= CursedEarthConfig.MOB_CAP) return spawnedAny
            val entry = pickWeighted(entries)
            val groupCount = if (entry.minCount == entry.maxCount) {
                entry.minCount
            } else {
                random.nextInt(entry.minCount, entry.maxCount + 1)
            }.coerceAtLeast(1)

            repeat(groupCount) {
                if (enemyCount >= CursedEarthConfig.MOB_CAP) return spawnedAny
                val location = findFreeSpawnLocation(world, baseLocation) ?: return spawnedAny
                if (spawnMob(world, location, entry.type)) {
                    enemyCount++
                    spawnedAny = true
                }
            }
        }
        if (spawnedAny) {
            spawnCooldownUntil[point] = world.gameTime +
                random.nextLong(CursedEarthConfig.SPAWN_COOLDOWN_MIN_TICKS, CursedEarthConfig.SPAWN_COOLDOWN_MAX_TICKS + 1)
        }
        return spawnedAny
    }

    /** 方块对应的空间是否已被任意实体碰撞箱占据。 */
    private fun isSpaceOccupied(world: World, above: Block): Boolean {
        val center = Location(world, above.x + 0.5, above.y + 0.5, above.z + 0.5)
        return world.getNearbyEntities(center, 1.0, 1.0, 1.0).any {
            it.isValid && it.boundingBox.overlaps(above.boundingBox)
        }
    }

    /** 在方块内随机取一个不与现有实体碰撞箱重叠的刷怪点；找不到则返回 null。 */
    private fun findFreeSpawnLocation(world: World, base: Location): Location? {
        repeat(CursedEarthConfig.SPAWN_LOCATION_TRIES) {
            val x = base.x + random.nextDouble(-CursedEarthConfig.SPAWN_OFFSET, CursedEarthConfig.SPAWN_OFFSET)
            val z = base.z + random.nextDouble(-CursedEarthConfig.SPAWN_OFFSET, CursedEarthConfig.SPAWN_OFFSET)
            val candidate = Location(world, x, base.y, z, random.nextFloat() * 360f, 0f)
            val box = BoundingBox(x - BODY_HALF_WIDTH, base.y, z - BODY_HALF_WIDTH, x + BODY_HALF_WIDTH, base.y + BODY_HEIGHT, z + BODY_HALF_WIDTH)
            val blocked = world.getNearbyEntities(candidate, 0.8, 1.0, 0.8).any {
                it.isValid && it.boundingBox.overlaps(box)
            }
            if (!blocked) return candidate
        }
        return null
    }

    private fun resolveSpawnTable(
        world: World,
        above: Block,
        settings: CursedEarthConfig.CursedEarthSettings,
    ): List<BiomeMobEntry> {
        val biomeEntries = if (settings.useBiomeSpawns) {
            BiomeSpawnTable.resolve(world, above.biome, above.x, above.y, above.z)
        } else {
            null
        }
        if (biomeEntries != null) {
            // 群系确实没有敌对生物（如蘑菇岛）时保持为空，不强行回退。
            return biomeEntries
        }
        // 反射失败或关闭群系刷怪时使用配置列表兜底，每组 1 只。
        return settings.fallbackMobs.map { BiomeMobEntry(it, 1, 1, 1) }
    }

    private fun pickWeighted(entries: List<BiomeMobEntry>): BiomeMobEntry {
        val total = entries.sumOf { it.weight.coerceAtLeast(1) }
        var roll = random.nextInt(total)
        for (entry in entries) {
            roll -= entry.weight.coerceAtLeast(1)
            if (roll < 0) return entry
        }
        return entries.last()
    }

    private fun spawnMob(world: World, location: Location, type: EntityType): Boolean {
        val clazz = type.entityClass?.asSubclass(LivingEntity::class.java) ?: return false
        // Paper 的 5 参数 spawn：显式指定 randomizeData = true 与 SPAWNER 原因。
        // SPAWNER 不参与原版自然刷怪判定，也不受光照 / 卓越火把等禁刷范围影响。
        return runCatching {
            world.spawn(
                location,
                clazz,
                CreatureSpawnEvent.SpawnReason.SPAWNER,
                true,
                null,
            )
            true
        }.getOrDefault(false)
    }

    /** 周期伤害前把原版受伤冷却压到的上限（tick）。 */
    private const val DAMAGE_COOLDOWN_TICKS = 10

    /** 刷怪位置碰撞检测用的通用生物包围盒半宽（格）与高度（格）。 */
    private const val BODY_HALF_WIDTH = 0.3
    private const val BODY_HEIGHT = 1.9
}

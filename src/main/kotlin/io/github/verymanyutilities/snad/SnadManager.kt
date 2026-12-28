package io.github.verymanyutilities.snad

import com.destroystokyo.paper.event.server.ServerTickEndEvent
import io.github.pylonmc.rebar.block.BlockStorage
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockLoadEvent
import io.github.pylonmc.rebar.event.RebarBlockPlaceEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.Bukkit
import org.bukkit.GameRules
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Ageable
import org.bukkit.block.data.type.Bamboo
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockGrowEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 子沙管理器：按原版随机刻规则加速可生长作物。
 *
 * 支持三种子沙（[SnadBlock] 同时用于普通子沙与红子沙，[SoulSnadBlock] 用于灵魂子沙）：
 * - 普通子沙 / 红子沙：加速上方甘蔗、仙人掌、竹子和海带，并对齐 Utilitarian 的
 *   `c:sand_growables` 行为（甘蔗 / 仙人掌 / 海带走自定义限高与年龄推进分支，竹子走原版随机刻）；
 * - 灵魂子沙：只加速其上方的下界疣（对应 `c:soul_sand_growables`），直接连续调用原版随机刻。
 *
 * Paper 没有自定义方块的随机刻钩子，这里与 [io.github.verymanyutilities.cursed.CursedEarthManager]
 * 采用相同方案：每个含已加载子沙的 16×16×16 分段每 tick 用 `randomTickSpeed` 次有放回抽样
 * 选中随机位置，命中子沙时按配置推进上方作物生长；`randomTickSpeed` 为 0 时不生效。
 *
 * 行为对齐 Utilitarian 的 `SnadBlock`（其 `c:sand_growables` 标签包含甘蔗、仙人掌、竹笋、竹子、海带、海带植株）：
 * - 甘蔗 / 仙人掌 / 海带：顶端未成熟时年龄一次推进 `growth-ticks` 并封顶；顶端已成熟且当前高度
 *   未达 `3 + extra-height`、目标格可替换时，在上方长高一格（突破原版 3 格限高）；海带长高时
 *   新海带年龄为 0、原顶端变为海带植株；
 * - 竹子：不套用自定义限高，完全走原版随机刻逻辑执行 `growth-ticks` 次（原版每次 1/3 概率长一格、
 *   亮度 ≥ 9、最多 16 格，并保留竹叶 / 粗细 / 停止生长阶段）；
 * - 高度达上限 / 目标格不可替换等无法走自定义生长分支时，按原版对应作物的 `randomTick` 规则
 *   近似执行 `growth-ticks` 次；
 * - 灵魂子沙：上方为下界疣时，按原版随机刻规则连续执行 `growth-ticks` 次（原版下界疣最高 3 格，
 *   成熟后自然停止，不套用 `extra-height`）；
 * - 每 tick 成功处理次数上限由 `snad.yml` 的 `max-growth-per-tick` 控制，0 表示不限制（与原模组一致）。
 */
object SnadManager : Listener {

    /** 原版 `GrowingPlantHeadBlock` 海带每随机刻的生长概率。 */
    private const val KELP_GROW_CHANCE = 0.14

    /** 原版竹子每随机刻的生长概率（1/3）。 */
    private const val BAMBOO_GROW_CHANCE = 1f / 3f

    /** 原版竹子最大自然高度。 */
    private const val BAMBOO_MAX_HEIGHT = 16

    /** 原版竹子从该高度起，新长出的竹子有 25% 概率进入 STAGE=1（停止继续生长）。 */
    private const val BAMBOO_STAGE_HEIGHT = 11

    /** 已加载子沙的坐标（[worldId] 使用世界 UID，避免持有 World 引用导致泄漏）。 */
    private data class SnadPoint(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    /** 16×16×16 分段坐标。 */
    private data class SectionKey(
        val worldId: UUID,
        val x: Int,
        val y: Int,
        val z: Int,
    )

    private val blocks = ConcurrentHashMap.newKeySet<SnadPoint>()

    /** 每个含已加载子沙的分段 → 分段内全部子沙坐标，随机刻按分段随机抽样。 */
    private val sections = ConcurrentHashMap<SectionKey, MutableSet<SnadPoint>>()

    private val random = Random.Default

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        // 幂等：重复初始化（例如插件重载）时清理旧状态并重新登记监听器。
        blocks.clear()
        sections.clear()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)

        // 补登记：插件重载时世界中可能已有加载好的子沙，不会再触发加载事件。
        runCatching {
            BlockStorage.getByType(SnadBlock::class.java).forEach { register(it.block) }
            BlockStorage.getByType(SoulSnadBlock::class.java).forEach { register(it.block) }
        }.onFailure { error ->
            plugin.logger.warning("扫描已加载的子沙失败: ${error.message}")
        }
    }

    fun shutdown() {
        blocks.clear()
        sections.clear()
        HandlerList.unregisterAll(this)
    }

    // ---- 方块登记 ----

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockPlace(event: RebarBlockPlaceEvent) {
        if (isSnad(event.rebarBlock)) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockLoad(event: RebarBlockLoadEvent) {
        if (isSnad(event.rebarBlock)) register(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (isSnad(event.rebarBlock)) unregister(event.block)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (isSnad(event.rebarBlock)) unregister(event.block)
    }

    private fun isSnad(rebarBlock: Any?): Boolean = rebarBlock is SnadBlock || rebarBlock is SoulSnadBlock

    private fun register(block: Block) {
        val point = SnadPoint(block.world.uid, block.x, block.y, block.z)
        blocks.add(point)
        sections.computeIfAbsent(sectionKeyOf(point)) { ConcurrentHashMap.newKeySet() }.add(point)
    }

    private fun unregister(block: Block) {
        unregisterPoint(SnadPoint(block.world.uid, block.x, block.y, block.z))
    }

    private fun unregisterPoint(point: SnadPoint) {
        blocks.remove(point)
        val key = sectionKeyOf(point)
        sections.computeIfPresent(key) { _, members ->
            members.remove(point)
            if (members.isEmpty()) null else members
        }
    }

    private fun sectionKeyOf(point: SnadPoint) = SectionKey(
        point.worldId,
        point.x shr 4,
        point.y shr 4,
        point.z shr 4,
    )

    // ---- 随机刻（加速生长）----

    @EventHandler
    fun onServerTickEnd(event: ServerTickEndEvent) {
        if (sections.isEmpty()) return
        val settings = SnadConfig.settings
        // 0 表示不限制（与原模组一致）；正数时限制每 tick 成功处理的子沙次数。
        var growthBudget = if (settings.maxGrowthPerTick > 0) settings.maxGrowthPerTick else Int.MAX_VALUE
        for ((section, members) in sections) {
            if (growthBudget <= 0) break
            val world = Bukkit.getWorld(section.worldId) ?: continue
            if (!world.isChunkLoaded(section.x, section.z)) continue
            val randomTickSpeed = world.getGameRuleValue(GameRules.RANDOM_TICK_SPEED)
            if (randomTickSpeed <= 0) continue
            repeat(randomTickSpeed) {
                if (growthBudget <= 0) return
                val point = SnadPoint(
                    section.worldId,
                    (section.x shl 4) + random.nextInt(16),
                    (section.y shl 4) + random.nextInt(16),
                    (section.z shl 4) + random.nextInt(16),
                )
                if (point !in members) return@repeat
                if (grow(world, point, settings)) {
                    growthBudget--
                }
            }
        }
    }

    /**
     * 单个子沙的一次随机刻：按上方作物类型分派到对应生长逻辑。
     *
     * @return 是否命中了受支持的作物（用于扣减每 tick 生长预算）。
     */
    private fun grow(
        world: World,
        point: SnadPoint,
        settings: SnadConfig.SnadSettings,
    ): Boolean {
        val snadBlock = world.getBlockAt(point.x, point.y, point.z)
        val rebarBlock = BlockStorage.get(snadBlock)
        if (rebarBlock !is SnadBlock && rebarBlock !is SoulSnadBlock) {
            unregisterPoint(point)
            return false
        }

        val baseY = point.y + 1
        if (baseY >= world.maxHeight) return false
        if (rebarBlock is SoulSnadBlock) {
            return growSoulSnad(world, point.x, baseY, point.z, settings)
        }
        return when (world.getBlockAt(point.x, baseY, point.z).type) {
            Material.SUGAR_CANE, Material.CACTUS -> growStackingCrop(world, point.x, baseY, point.z, settings)
            Material.KELP, Material.KELP_PLANT -> growKelp(world, point.x, baseY, point.z, settings)
            Material.BAMBOO, Material.BAMBOO_SAPLING -> growBamboo(world, point.x, baseY, point.z, settings)
            else -> false
        }
    }

    // ---- 灵魂子沙：下界疣 ----

    /**
     * 灵魂子沙（Soul Snad）：对应 Utilitarian `SoulSnadBlock.tick` 的行为，只加速上方的下界疣，
     * 对上方方块连续执行 `growth-ticks` 次原版随机刻（不做自定义限高；原版下界疣最高 3 格，
     * 成熟后自然停止）。
     *
     * 直接调用 Paper 的 `Block.randomTick()`，由服务端按原版下界疣规则执行并触发 `BlockGrowEvent`。
     */
    private fun growSoulSnad(
        world: World,
        x: Int,
        baseY: Int,
        z: Int,
        settings: SnadConfig.SnadSettings,
    ): Boolean {
        val wart = world.getBlockAt(x, baseY, z)
        if (wart.type != Material.NETHER_WART) return false
        if (!wart.blockData.isRandomlyTicked) return false
        repeat(settings.growthTicks) {
            val current = world.getBlockAt(x, baseY, z)
            if (current.type != Material.NETHER_WART || !current.blockData.isRandomlyTicked) return true
            current.randomTick()
        }
        return true
    }

    // ---- 甘蔗 / 仙人掌 ----

    /**
     * 甘蔗 / 仙人掌：使用 Utilitarian 的自定义生长分支（年龄推进 + 突破 3 格限高），
     * 高度达上限或目标格不可替换时退化为原版 randomTick 近似。
     */
    private fun growStackingCrop(
        world: World,
        x: Int,
        baseY: Int,
        z: Int,
        settings: SnadConfig.SnadSettings,
    ): Boolean {
        val crop = world.getBlockAt(x, baseY, z).type
        var height = 1
        while (height < SnadConfig.MAX_SCAN_HEIGHT) {
            val nextY = baseY + height
            if (nextY >= world.maxHeight) break
            if (world.getBlockAt(x, nextY, z).type != crop) break
            height++
        }

        val topY = baseY + height - 1
        val top = world.getBlockAt(x, topY, z)
        val ageable = top.blockData as? Ageable ?: return false
        val maxAge = ageable.maximumAge

        val targetY = baseY + height
        val target = if (targetY < world.maxHeight) world.getBlockAt(x, targetY, z) else null
        // 对应 Utilitarian 生长分支条件：有年龄属性 && i < 4 + extraHeight（即 height < 3 + extraHeight）
        // && 目标未越界且 canBeReplaced。额外保留 Rebar 方块保护，避免覆盖其他插件方块破坏数据。
        val canGrowHigher = height < settings.maxHeight
            && target != null
            && target.isReplaceable
            && !BlockStorage.isRebarBlock(target)

        if (!canGrowHigher) {
            // 原模组在高度上限 / 上方被阻挡时对顶端执行 growthTicks 次原版 randomTick：
            // 甘蔗需亮度 >= 9 才推进年龄；仙人掌需上方为空气且高度 < 3。
            val canAdvance = when (crop) {
                Material.SUGAR_CANE -> top.lightLevel >= 9
                Material.CACTUS -> height < SnadConfig.BASE_MAX_HEIGHT &&
                    topY + 1 < world.maxHeight &&
                    world.getBlockAt(x, topY + 1, z).type.isAir
                else -> false
            }
            if (canAdvance) advanceAge(top, ageable, settings.growthTicks)
            return true
        }

        if (ageable.age >= maxAge) {
            // 顶端已成熟：长高一格，并把原顶端年龄归零（对应原版 grownState age=0）。
            val newState = crop.createBlockData()
            val snapshot = target.state.apply { blockData = newState }
            if (!BlockGrowEvent(target, snapshot).callEvent()) return true
            target.setBlockData(newState, true)
            if (ageable.age != 0) {
                ageable.age = 0
                top.setBlockData(ageable, false)
            }
        } else {
            // 本次命中前尚未成熟：只推进年龄并封顶，下一次命中再长高。
            advanceAge(top, ageable, settings.growthTicks)
        }
        return true
    }

    // ---- 海带 ----

    /**
     * 海带（海带 / 海带植株）：对应 Utilitarian 中走 `GrowingPlantHeadBlock` 的主分支。
     *
     * 顶端必须是带年龄的海带头部（[Material.KELP]）；长高时在上方生成年龄 0 的海带，
     * 原顶端变为海带植株（[Material.KELP_PLANT]）。高度达上限或上方被阻挡时按原版
     * `GrowingPlantHeadBlock.randomTick` 规则（14% 概率、上方为水、年龄 +1）执行。
     */
    private fun growKelp(
        world: World,
        x: Int,
        baseY: Int,
        z: Int,
        settings: SnadConfig.SnadSettings,
    ): Boolean {
        var height = 1
        while (height < SnadConfig.MAX_SCAN_HEIGHT) {
            val nextY = baseY + height
            if (nextY >= world.maxHeight) break
            val type = world.getBlockAt(x, nextY, z).type
            if (type != Material.KELP && type != Material.KELP_PLANT) break
            height++
        }

        val topY = baseY + height - 1
        val top = world.getBlockAt(x, topY, z)
        // 顶端不是海带头部（无 age 属性）时，原版 randomTick 对海带植株无效果。
        if (top.type != Material.KELP) return false
        val ageable = top.blockData as? Ageable ?: return false
        val maxAge = ageable.maximumAge

        val targetY = baseY + height
        val target = if (targetY < world.maxHeight) world.getBlockAt(x, targetY, z) else null
        val canGrowHigher = height < settings.maxHeight
            && target != null
            && target.isReplaceable
            && !BlockStorage.isRebarBlock(target)

        if (!canGrowHigher) {
            vanillaKelpTicks(world, x, topY, z, settings.growthTicks)
            return true
        }

        if (ageable.age >= maxAge) {
            // 原模组：放置海带头部默认状态（age=0），并把原顶端替换为海带植株。
            val newState = Material.KELP.createBlockData()
            val snapshot = target.state.apply { blockData = newState }
            if (!BlockGrowEvent(target, snapshot).callEvent()) return true
            target.setBlockData(newState, true)
            top.setBlockData(Material.KELP_PLANT.createBlockData(), false)
        } else {
            advanceAge(top, ageable, settings.growthTicks)
        }
        return true
    }

    /**
     * 近似原版 `GrowingPlantHeadBlock.randomTick` 连续执行 [ticks] 次：
     * 年龄 < 25、14% 概率、上方为水时，在上方生成年龄 +1 的海带并把当前顶端变为海带植株。
     * 一次成功后再无空间生长，因此成功后直接结束。
     */
    private fun vanillaKelpTicks(world: World, x: Int, topY: Int, z: Int, ticks: Int) {
        val top = world.getBlockAt(x, topY, z)
        if (top.type != Material.KELP) return
        val ageable = top.blockData as? Ageable ?: return
        val maxAge = ageable.maximumAge
        // 原版 isRandomlyTicking：AGE < 25 才会随机刻。
        if (ageable.age >= maxAge) return
        val age = ageable.age
        repeat(ticks) {
            if (random.nextDouble() >= KELP_GROW_CHANCE) return@repeat
            if (topY + 1 >= world.maxHeight) return@repeat
            val above = world.getBlockAt(x, topY + 1, z)
            if (above.type != Material.WATER) return@repeat
            val newHead = (Material.KELP.createBlockData() as Ageable).apply {
                this.age = minOf(maxAge, age + 1)
            }
            val snapshot = above.state.apply { blockData = newHead }
            if (!BlockGrowEvent(above, snapshot).callEvent()) return
            above.setBlockData(newHead, true)
            top.setBlockData(Material.KELP_PLANT.createBlockData(), false)
            return
        }
    }

    // ---- 竹子 ----

    /**
     * 竹子 / 竹笋：原模组对竹子不套用自定义限高，而是走 else 分支对顶端连续执行
     * `growth-ticks` 次原版 randomTick（原版 `BambooStalkBlock` / `BambooSaplingBlock`），
     * 每次命中最多长高一格，自然高度上限仍为原版的 12~16 格。
     */
    private fun growBamboo(
        world: World,
        x: Int,
        baseY: Int,
        z: Int,
        settings: SnadConfig.SnadSettings,
    ): Boolean {
        val topY = if (world.getBlockAt(x, baseY, z).type == Material.BAMBOO_SAPLING) {
            baseY
        } else {
            var height = 1
            while (height < SnadConfig.MAX_SCAN_HEIGHT) {
                val nextY = baseY + height
                if (nextY >= world.maxHeight) break
                if (world.getBlockAt(x, nextY, z).type != Material.BAMBOO) break
                height++
            }
            baseY + height - 1
        }
        repeat(settings.growthTicks) {
            if (vanillaBambooTick(world, x, topY, z)) return true
        }
        return true
    }

    /**
     * 执行一次原版竹子随机刻；成功长高返回 true。
     */
    private fun vanillaBambooTick(world: World, x: Int, y: Int, z: Int): Boolean {
        val block = world.getBlockAt(x, y, z)
        return when (block.type) {
            Material.BAMBOO_SAPLING -> {
                if (y + 1 >= world.maxHeight) return false
                val above = world.getBlockAt(x, y + 1, z)
                if (random.nextInt(3) != 0 || !above.type.isAir || above.lightLevel < 9) return false
                // 原版 BambooSaplingBlock.growBamboo：在竹笋上方放置带少量竹叶的竹子，
                // 竹笋本身会在邻块更新（updateShape）时变为竹子。
                val data = (Material.BAMBOO.createBlockData() as Bamboo).apply {
                    leaves = Bamboo.Leaves.SMALL
                }
                val snapshot = above.state.apply { blockData = data }
                if (!BlockGrowEvent(above, snapshot).callEvent()) return false
                above.setBlockData(data, true)
                true
            }

            Material.BAMBOO -> {
                val bamboo = block.blockData as? Bamboo ?: return false
                // 原版 isRandomlyTicking：只有 STAGE == 0 才随机刻。
                if (bamboo.stage != 0) return false
                if (random.nextFloat() >= BAMBOO_GROW_CHANCE) return false
                if (y + 1 >= world.maxHeight) return false
                val above = world.getBlockAt(x, y + 1, z)
                if (!above.type.isAir || above.lightLevel < 9) return false
                val height = countBambooBelow(world, x, y, z) + 1
                if (height >= BAMBOO_MAX_HEIGHT) return false
                growBambooStalk(world, block, bamboo, height)
            }

            else -> false
        }
    }

    /** 原版 `getHeightBelowUpToMax`：统计当前竹子下方连续竹子的数量（最多 16）。 */
    private fun countBambooBelow(world: World, x: Int, y: Int, z: Int): Int {
        var count = 0
        while (count < BAMBOO_MAX_HEIGHT) {
            val belowY = y - 1 - count
            if (belowY < world.minHeight) break
            if (world.getBlockAt(x, belowY, z).type != Material.BAMBOO) break
            count++
        }
        return count
    }

    /**
     * 复刻原版 `BambooStalkBlock.growBamboo`：根据高度与下方竹叶计算新竹子的 age / leaves / stage，
     * 放置到上方，并在需要时更新下方两格的竹叶。
     */
    private fun growBambooStalk(world: World, block: Block, state: Bamboo, height: Int): Boolean {
        val x = block.x
        val y = block.y
        val z = block.z
        val belowIsBamboo = y - 1 >= world.minHeight && world.getBlockAt(x, y - 1, z).type == Material.BAMBOO
        val twoBelowIsBamboo = y - 2 >= world.minHeight && world.getBlockAt(x, y - 2, z).type == Material.BAMBOO

        var leaves = Bamboo.Leaves.SMALL
        var shouldUpdateOthers = false
        if (belowIsBamboo) {
            val belowLeaves = (world.getBlockAt(x, y - 1, z).blockData as? Bamboo)?.leaves
            if (belowLeaves != null && belowLeaves != Bamboo.Leaves.NONE) {
                leaves = Bamboo.Leaves.LARGE
                if (twoBelowIsBamboo) shouldUpdateOthers = true
            }
        }

        val newAge = if (state.age != 1 && !twoBelowIsBamboo) 0 else 1
        val newStage = if ((height < BAMBOO_STAGE_HEIGHT || random.nextFloat() >= 0.25f) && height != 15) 0 else 1

        val target = block.getRelative(BlockFace.UP)
        if (!target.type.isAir) return false
        val newState = (Material.BAMBOO.createBlockData() as Bamboo).apply {
            age = newAge
            this.leaves = leaves
            stage = newStage
        }
        val snapshot = target.state.apply { blockData = newState }
        if (!BlockGrowEvent(target, snapshot).callEvent()) return false
        target.setBlockData(newState, true)

        if (shouldUpdateOthers) {
            val below = world.getBlockAt(x, y - 1, z)
            (below.blockData as? Bamboo)?.let { data ->
                data.leaves = Bamboo.Leaves.SMALL
                below.setBlockData(data, true)
            }
            val twoBelow = world.getBlockAt(x, y - 2, z)
            (twoBelow.blockData as? Bamboo)?.let { data ->
                data.leaves = Bamboo.Leaves.NONE
                twoBelow.setBlockData(data, true)
            }
        }
        return true
    }

    // ---- 通用 ----

    /** 将作物的年龄推进 [ticks] 并封顶到最大年龄；不触发邻块更新（对齐原版 UPDATE_INVISIBLE）。 */
    private fun advanceAge(block: Block, ageable: Ageable, ticks: Int) {
        val newAge = minOf(ageable.maximumAge, ageable.age + ticks)
        if (newAge != ageable.age) {
            ageable.age = newAge
            block.setBlockData(ageable, false)
        }
    }
}

package io.github.verymanyutilities.trading

import com.destroystokyo.paper.entity.villager.ReputationType
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.papermc.paper.event.player.PlayerTradeEvent
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.Statistic
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.AbstractVillager
import org.bukkit.entity.ExperienceOrb
import org.bukkit.entity.Player
import org.bukkit.entity.Villager
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityTransformEvent
import org.bukkit.event.entity.VillagerAcquireTradeEvent
import org.bukkit.event.entity.VillagerCareerChangeEvent
import org.bukkit.event.entity.VillagerReplenishTradeEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.MerchantRecipe
import org.bukkit.inventory.PlayerInventory
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import java.util.UUID
import kotlin.math.floor
import kotlin.math.max
import kotlin.random.Random

/** 一次交易尝试的结果；[messageKey] 为失败时发给玩家的 `message.trading_post.*` 子键。 */
internal enum class TradeOutcome(val messageKey: String?) {
    SUCCESS(null),
    TOO_FAR("too_far"),
    VILLAGER_GONE("villager_gone"),
    SOLD_OUT("sold_out"),
    CHANGED("changed"),
    NOT_ENOUGH_ITEMS("not_enough_items"),
    INVENTORY_FULL("inventory_full"),
    CANCELLED(null),
}

/**
 * 按物品类型匹配（与 Rebar `ItemChoice.addFuzzy(ItemTypeWrapper)` 一致）：
 * 忽略附魔、染色、自定义名等组件差异；原版类型不会匹配同材质的 Rebar 自定义物品。
 */
internal fun matchesItemType(template: ItemStack, stack: ItemStack?): Boolean {
    if (template.isEmpty || stack == null || stack.isEmpty) return false
    return ItemTypeWrapper(template).matches(stack)
}

/** 一条报价的唯一标识：来源村民 + 村民报价列表中的索引。 */
internal data class TradeOfferKey(val villagerUuid: UUID, val offerIndex: Int)

/**
 * 贸易站界面中的一条交易快照：来源村民（UUID + 原报价索引）与展示所需的全部数据。
 *
 * [costA] 是已经按查看者声望 / 需求 / 英雄效果折算后的第一原料，[baseCostA] 与 [costB] 保持原价，
 * 用于点击时校验村民的交易是否仍与打开界面时一致。
 */
internal data class TradeEntry(
    val villagerUuid: UUID,
    val offerIndex: Int,
    val result: ItemStack,
    val baseCostA: ItemStack,
    val costA: ItemStack,
    val costB: ItemStack?,
    val uses: Int,
    val maxUses: Int,
    val villagerName: Component,
    val level: Int,
    /** 村民当前经验值，与 [level] 一起作为村民等级排序依据。 */
    val villagerExperience: Int,
    /** 村民到贸易站方块中心的距离（格），默认排序的末级依据。 */
    val distance: Double,
    /**
     * 该交易在界面打开期间是否仍然可用。村民死亡、转职、离开范围或报价被替换后变为 false，
     * 条目仍保留在原位置并用屏障占位，不改变交易列表。
     */
    val available: Boolean = true,
) {
    val key: TradeOfferKey get() = TradeOfferKey(villagerUuid, offerIndex)
    val soldOut: Boolean get() = uses >= maxUses
}

/** 扫描到的单条村民报价原始数据（与查看者无关，可在同一 tick 内共享给多个玩家）。 */
private class RawOffer(
    val index: Int,
    val result: ItemStack,
    val baseCostA: ItemStack,
    val costB: ItemStack?,
    val uses: Int,
    val maxUses: Int,
    val demand: Int,
    val priceMultiplier: Float,
    val ignoreDiscounts: Boolean,
)

/** 扫描到的单个村民原始数据；[villager] 仅在扫描发生的同一 tick 内使用（缓存按 tick 失效）。 */
private class RawVillager(
    val villager: Villager,
    val uuid: UUID,
    val name: Component,
    val level: Int,
    val experience: Int,
    val distance: Double,
    val offers: List<RawOffer>,
)

private data class BlockKey(val worldId: UUID, val x: Int, val y: Int, val z: Int) {
    companion object {
        fun of(block: Block): BlockKey = BlockKey(block.world.uid, block.x, block.y, block.z)
    }
}

private class CachedSnapshot(val tick: Int, val villagers: List<RawVillager>)

/**
 * 贸易站的核心逻辑：扫描附近原版村民、汇总交易、折算价格并执行交易。
 *
 * 交易完全复刻原版村民交易的关键语义：
 * - 第一原料数量 = 原价 + max(0, floor(原价 × demand × priceMultiplier)) + 声望折扣 + 英雄效果折扣，
 *   并限制在 `[1, 最大堆叠]`（对应 `Villager#updateSpecialPrices` 与 `MerchantOffer#getModifiedCostCount`）；
 * - 成交时消耗村民原报价的 `uses`、给予村民经验并检查升级（1→2 需 10、2→3 需 70、3→4 需 150、4→5 需 250），
 *   按原版生成经验球、播放村民音效与粒子；
 * - 触发 Paper 的 [PlayerTradeEvent]，其它插件可以像原版交易一样拦截。
 *
 * 性能相关：
 * - 扫描结果按「方块 + 当前 tick」缓存，同一 tick 内多个打开界面的玩家共享一次扫描；
 * - 声望 / 英雄折扣按村民与玩家各只计算一次，应用于该村民全部报价；
 * - 交易按 UUID 取实体（`World#getEntity`）而非每次重新扫描周围实体。
 */
internal object TradingPostManager : Listener {

    /** 玩家与贸易站方块的最大交互距离（格）。 */
    private const val MAX_USE_DISTANCE = 8.0

    /** 主背包 0–35 格（含快捷栏）；36–39 为盔甲，40 为副手。 */
    private const val MAIN_INVENTORY_END = 35
    private const val OFFHAND_SLOT = 40

    /** 村民升级所需经验，索引为当前等级（1→2、2→3、3→4、4→5）。 */
    private val LEVEL_UP_XP = intArrayOf(0, 10, 70, 150, 250)

    /** 仅保留当前 tick 的方块扫描缓存（主线程访问）。 */
    private val snapshotCache = HashMap<BlockKey, CachedSnapshot>()

    // ---- 扫描与缓存 ----

    /** 清除指定世界的扫描缓存（村民数据变化时由事件触发）。 */
    fun invalidateWorld(world: World) {
        if (snapshotCache.isEmpty()) return
        val id = world.uid
        snapshotCache.entries.removeIf { it.key.worldId == id }
    }

    private fun snapshotFor(block: Block, forceRescan: Boolean): List<RawVillager> {
        val key = BlockKey.of(block)
        val tick = Bukkit.getCurrentTick()
        if (!forceRescan) {
            val cached = snapshotCache[key]
            if (cached != null && cached.tick == tick) return cached.villagers
        }
        val scanned = scanVillagers(block)
        // 缓存按 tick 失效：仅保留本次扫描所在 tick 的结果，同时释放旧 tick 的实体引用。
        if (snapshotCache.isNotEmpty()) snapshotCache.entries.removeIf { it.value.tick != tick }
        snapshotCache[key] = CachedSnapshot(tick, scanned)
        return scanned
    }

    /**
     * 扫描贸易站周围可交易的原版村民（按距离由近到远、最多取配置上限），
     * 并生成与查看者无关的原始报价快照。
     */
    private fun scanVillagers(block: Block): List<RawVillager> {
        val settings = TradingPostConfig.settings
        val center = block.location.toCenterLocation()
        val radius = settings.radius
        val candidates = block.world.getNearbyEntitiesByType(Villager::class.java, center, radius, radius, radius) {
            isTradeable(it)
        }
        if (candidates.isEmpty()) return emptyList()

        val villagers = candidates.sortedBy { it.location.distanceSquared(center) }
        val limit = minOf(villagers.size, settings.maxVillagers)
        val result = ArrayList<RawVillager>(limit)
        for (i in 0 until limit) {
            val villager = villagers[i]
            val recipes = runCatching { villager.recipes }.getOrNull() ?: continue
            val offers = ArrayList<RawOffer>(recipes.size)
            for ((index, recipe) in recipes.withIndex()) {
                val ingredients = recipe.ingredients
                if (ingredients.isEmpty()) continue
                offers.add(
                    RawOffer(
                        index = index,
                        result = recipe.result.clone(),
                        baseCostA = ingredients[0].clone(),
                        costB = ingredients.getOrNull(1)?.clone(),
                        uses = recipe.uses,
                        maxUses = recipe.maxUses,
                        demand = recipe.demand,
                        priceMultiplier = recipe.priceMultiplier,
                        ignoreDiscounts = recipe.shouldIgnoreDiscounts(),
                    )
                )
            }
            if (offers.isEmpty()) continue
            result.add(
                RawVillager(
                    villager = villager,
                    uuid = villager.uniqueId,
                    name = villagerName(villager),
                    level = villager.villagerLevel,
                    experience = villager.villagerExperience,
                    distance = villager.location.distance(center),
                    offers = offers,
                )
            )
        }
        return result
    }

    /** 有职业、成年且存活的村民才能交易（失业与傻子村民没有交易）。 */
    private fun isTradeable(villager: Villager): Boolean {
        if (villager.isDead || !villager.isValid) return false
        if (!villager.isAdult) return false
        val profession = villager.profession
        return profession != Villager.Profession.NONE && profession != Villager.Profession.NITWIT
    }

    /**
     * 汇总 [player] 视角下 [block] 周围全部村民的交易条目（含折算后的价格与村民距离）。
     * [forceRescan] 为 true 时忽略同 tick 缓存重新扫描（打开界面、手动刷新、交易后刷新使用）。
     */
    fun buildEntries(player: Player, block: Block, forceRescan: Boolean = false): List<TradeEntry> {
        val snapshot = snapshotFor(block, forceRescan)
        if (snapshot.isEmpty()) return emptyList()
        val heroDiscount = heroDiscount(player)
        val playerId = player.uniqueId
        val entries = ArrayList<TradeEntry>(snapshot.sumOf { it.offers.size })
        for (raw in snapshot) {
            val villager = raw.villager
            if (!isTradeable(villager)) continue
            val reputation = reputation(villager, playerId)
            for (offer in raw.offers) {
                entries.add(
                    TradeEntry(
                        villagerUuid = raw.uuid,
                        offerIndex = offer.index,
                        result = offer.result,
                        baseCostA = offer.baseCostA,
                        costA = adjustedCostA(
                            offer.baseCostA,
                            offer.demand,
                            offer.priceMultiplier,
                            offer.ignoreDiscounts,
                            reputation,
                            heroDiscount,
                        ),
                        costB = offer.costB,
                        uses = offer.uses,
                        maxUses = offer.maxUses,
                        villagerName = raw.name,
                        level = raw.level,
                        villagerExperience = raw.experience,
                        distance = raw.distance,
                    )
                )
            }
        }
        return entries
    }

    /**
     * 交易后的刷新：强制重新扫描并更新价格 / 次数 / 等级，但保持 [current] 中的原有顺序，
     * 避免交易后列表重新排序；村民升级解锁的新报价按默认顺序追加到末尾，
     * 不可用的旧交易保留原位置并标记为不可用（界面用屏障占位）。
     */
    fun refreshEntries(player: Player, block: Block, current: List<TradeEntry>): List<TradeEntry> {
        val fresh = buildEntries(player, block, forceRescan = true)
        if (current.isEmpty()) return fresh
        return mergeEntries(current, fresh)
    }

    /**
     * 按 [current] 的原有顺序合并最新扫描结果 [fresh]：
     * - 同一位置且报价内容未变的交易更新为最新数据（恢复可用状态）；
     * - 报价消失或被替换（村民死亡 / 转职 / 离开范围等）的旧交易保留原位并标记为不可用；
     * - 全新的报价（如村民升级解锁）追加到末尾。
     *
     * 这样打开界面后交易列表不会因为村民变化而缩短、重排或替换。
     */
    fun mergeEntries(current: List<TradeEntry>, fresh: List<TradeEntry>): List<TradeEntry> {
        val freshByKey = fresh.associateBy { it.key }
        val oldKeys = HashSet<TradeOfferKey>(current.size)
        val merged = ArrayList<TradeEntry>(maxOf(current.size, fresh.size))
        for (old in current) {
            if (!oldKeys.add(old.key)) continue
            val candidate = freshByKey[old.key]
            if (candidate != null && sameOfferData(old, candidate)) {
                merged.add(candidate)
            } else {
                merged.add(if (old.available) old.copy(available = false) else old)
            }
        }
        for (entry in fresh) {
            if (entry.key !in oldKeys) merged.add(entry)
        }
        return merged
    }

    /** 判断两条快照是否为同一笔报价（产物、第一原料、第二原料的物品与基础数量都一致）。 */
    private fun sameOfferData(a: TradeEntry, b: TradeEntry): Boolean {
        if (!sameStack(a.result, b.result) || !sameStack(a.baseCostA, b.baseCostA)) return false
        val costB = a.costB
        val otherB = b.costB
        return when {
            costB == null -> otherB == null
            otherB == null -> false
            else -> sameStack(costB, otherB)
        }
    }

    private fun sameStack(a: ItemStack, b: ItemStack): Boolean =
        a.amount == b.amount && a.isSimilar(b)

    /** 村民展示名：有自定义名时用自定义名，否则用职业名（`entity.minecraft.villager.<职业>`）。 */
    private fun villagerName(villager: Villager): Component =
        villager.customName()
            ?: Component.translatable("entity.minecraft.villager.${villager.profession.key.key}")

    // ---- 价格 ----

    /** 玩家「村庄英雄」效果的折扣系数（`0.3 + 0.0625 × 等级`），无效果时为 null。 */
    private fun heroDiscount(player: Player): Double? {
        val hero = player.getPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE) ?: return null
        return 0.3 + 0.0625 * hero.amplifier
    }

    /**
     * 计算 [player] 购买该报价第一原料时实际需要支付的数量（复刻原版 `MerchantOffer#getCostA`）。
     *
     * 原版把 `demand` 与 `specialPrice` 保存在报价对象上、由打开交易界面的玩家触发刷新；
     * 贸易站直接按玩家实时计算，避免沿用上一个打开村民界面的玩家留下的折扣。
     */
    private fun adjustedCostA(
        base: ItemStack,
        demand: Int,
        priceMultiplier: Float,
        ignoreDiscounts: Boolean,
        reputation: Int,
        heroDiscount: Double?,
    ): ItemStack {
        val baseCount = base.amount
        val demandAdjustment = max(0, floor((baseCount * demand).toFloat() * priceMultiplier).toInt())
        val special = specialPrice(baseCount, priceMultiplier, ignoreDiscounts, reputation, heroDiscount)
        val count = (baseCount + demandAdjustment + special).coerceIn(1, base.maxStackSize)
        return base.clone().apply { amount = count }
    }

    /** 复刻 `Villager#updateSpecialPrices`：声望折扣（按价格倍率缩放）+ 英雄效果折扣。 */
    private fun specialPrice(
        baseCount: Int,
        priceMultiplier: Float,
        ignoreDiscounts: Boolean,
        reputation: Int,
        heroDiscount: Double?,
    ): Int {
        if (ignoreDiscounts) return 0
        var special = 0
        if (reputation != 0) {
            special -= floor(reputation.toFloat() * priceMultiplier).toInt()
        }
        if (heroDiscount != null) {
            special -= max(1, floor(heroDiscount * baseCount).toInt())
        }
        return special
    }

    /**
     * 玩家对村民的声望总值（复刻 `GossipContainer` 的加权求和）。
     * 权重与 `GossipType` 一致：major_negative -5 / minor_negative -1 / minor_positive 1 / major_positive 5 / trading 1。
     */
    private fun reputation(villager: Villager, playerId: UUID): Int {
        val reputation = villager.getReputation(playerId)
        var total = 0
        for (type in ReputationType.entries) {
            val weight = when (type) {
                ReputationType.MAJOR_NEGATIVE -> -5
                ReputationType.MINOR_NEGATIVE -> -1
                ReputationType.MINOR_POSITIVE -> 1
                ReputationType.MAJOR_POSITIVE -> 5
                ReputationType.TRADING -> 1
            }
            total += reputation.getReputation(type) * weight
        }
        return total
    }

    // ---- 交易执行 ----

    /**
     * 执行一次远程交易：校验距离与报价是否仍有效，检查原料与背包空间，
     * 触发 [PlayerTradeEvent] 后扣除原料、发放产物并同步村民的报价使用次数与经验。
     */
    fun executeTrade(player: Player, block: Block, entry: TradeEntry): TradeOutcome {
        if (!withinReach(player, block)) return TradeOutcome.TOO_FAR
        val villager = findVillager(block, entry.villagerUuid) ?: return TradeOutcome.VILLAGER_GONE
        val recipes = runCatching { villager.recipes }.getOrNull() ?: return TradeOutcome.CHANGED
        val recipe = recipes.getOrNull(entry.offerIndex) ?: return TradeOutcome.CHANGED
        if (!sameOffer(recipe, entry)) return TradeOutcome.CHANGED
        if (recipe.uses >= recipe.maxUses) return TradeOutcome.SOLD_OUT

        val costA = adjustedCostA(
            recipe.ingredients[0],
            recipe.demand,
            recipe.priceMultiplier,
            recipe.shouldIgnoreDiscounts(),
            reputation(villager, player.uniqueId),
            heroDiscount(player),
        )
        val costB = recipe.ingredients.getOrNull(1)?.clone()
        val inventory = player.inventory
        if (!hasItems(inventory, costA, costB)) return TradeOutcome.NOT_ENOUGH_ITEMS

        val event = PlayerTradeEvent(player, villager, recipe, true, true)
        if (!event.callEvent()) return TradeOutcome.CANCELLED

        // 先扣除原料，再检查产物能否放入背包；放不下时把原料退回（放不下的掉落在地上，避免丢失）。
        removeItems(inventory, costA)
        if (costB != null) removeItems(inventory, costB)
        val result = recipe.result
        if (!canFit(inventory, result)) {
            returnItems(player, costA, costB)
            return TradeOutcome.INVENTORY_FULL
        }
        inventory.addItem(result)

        // 使用次数：直接更新原报价（CraftMerchantRecipe 绑定在村民的真实 MerchantOffer 上），
        // 再 setRecipe 一次，兼容未来 getRecipes 返回副本的情况。
        if (event.willIncreaseTradeUses()) {
            recipe.uses = recipe.uses + 1
            villager.setRecipe(entry.offerIndex, recipe)
        }
        if (event.isRewardingExp()) rewardVillager(villager, recipe)

        val world = villager.world
        world.playSound(villager.location, Sound.ENTITY_VILLAGER_YES, SoundCategory.NEUTRAL, 1.0f, 1.0f)
        world.spawnParticle(
            Particle.HAPPY_VILLAGER,
            villager.location.clone().add(0.0, 1.0, 0.0),
            5,
            0.3,
            0.4,
            0.3,
            0.0,
        )
        player.incrementStatistic(Statistic.TRADED_WITH_VILLAGER)
        return TradeOutcome.SUCCESS
    }

    /** 按 UUID 直接定位村民并校验其仍在扫描半径内且可交易（避免重新扫描周围全部实体）。 */
    private fun findVillager(block: Block, uuid: UUID): Villager? {
        val villager = block.world.getEntity(uuid) as? Villager ?: return null
        if (!isTradeable(villager)) return null
        val radius = TradingPostConfig.settings.radius
        val center = block.location.toCenterLocation()
        return if (villager.location.distanceSquared(center) <= radius * radius) villager else null
    }

    /** 校验村民当前报价是否仍与界面快照一致（产物与两份原料的种类、数量都相同）。 */
    private fun sameOffer(recipe: MerchantRecipe, entry: TradeEntry): Boolean {
        val result = recipe.result
        if (!result.isSimilar(entry.result) || result.amount != entry.result.amount) return false
        val ingredients = recipe.ingredients
        if (ingredients.isEmpty()) return false
        val first = ingredients[0]
        if (!first.isSimilar(entry.baseCostA) || first.amount != entry.baseCostA.amount) return false
        val second = ingredients.getOrNull(1)
        return when {
            second == null -> entry.costB == null
            entry.costB == null -> false
            else -> second.isSimilar(entry.costB) && second.amount == entry.costB.amount
        }
    }

    /** 复刻 `Villager#rewardTradeXp`：增加村民经验、检查升级（每次交易最多升一级）并生成经验球。 */
    private fun rewardVillager(villager: Villager, recipe: MerchantRecipe) {
        val newXp = villager.villagerExperience + recipe.villagerExperience
        villager.setVillagerExperience(newXp)
        val level = villager.villagerLevel
        var leveledUp = false
        if (level in 1..4 && newXp >= LEVEL_UP_XP[level] && villager.increaseLevel(1)) {
            leveledUp = true
            villager.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, 200, 0))
        }
        if (recipe.hasExperienceReward()) {
            val amount = 3 + Random.nextInt(4) + if (leveledUp) 5 else 0
            villager.world.spawn(villager.location.clone().add(0.0, 0.5, 0.0), ExperienceOrb::class.java) { orb ->
                orb.experience = amount
            }
        }
    }

    private fun withinReach(player: Player, block: Block): Boolean {
        if (player.world != block.world) return false
        val distanceSquared = player.location.distanceSquared(block.location.toCenterLocation())
        return distanceSquared <= MAX_USE_DISTANCE * MAX_USE_DISTANCE
    }

    // ---- 背包操作 ----

    private fun hasItems(inventory: PlayerInventory, costA: ItemStack, costB: ItemStack?): Boolean {
        if (!hasItem(inventory, costA)) return false
        if (costB == null) return true
        // 两份原料是同一种物品时必须合计数量，避免各自单独判定通过但合计不足。
        if (matchesItemType(costA, costB)) return countItem(inventory, costA) >= costA.amount + costB.amount
        return hasItem(inventory, costB)
    }

    private fun hasItem(inventory: PlayerInventory, item: ItemStack): Boolean = countItem(inventory, item) >= item.amount

    private fun countItem(inventory: PlayerInventory, item: ItemStack): Int {
        val type = ItemTypeWrapper(item)
        var total = 0
        for (slot in 0..MAIN_INVENTORY_END) {
            val stack = inventory.getItem(slot) ?: continue
            if (type.matches(stack)) total += stack.amount
        }
        val offhand = inventory.getItem(OFFHAND_SLOT)
        if (offhand != null && type.matches(offhand)) total += offhand.amount
        return total
    }

    /** 从主背包（含快捷栏）与副手扣除 [item] 指定数量；调用前已确认数量充足。 */
    private fun removeItems(inventory: PlayerInventory, item: ItemStack) {
        val type = ItemTypeWrapper(item)
        var remaining = item.amount
        for (slot in 0..MAIN_INVENTORY_END) {
            if (remaining <= 0) return
            val stack = inventory.getItem(slot) ?: continue
            if (!type.matches(stack)) continue
            val take = minOf(remaining, stack.amount)
            stack.amount -= take
            inventory.setItem(slot, if (stack.amount <= 0) null else stack)
            remaining -= take
        }
        if (remaining > 0) {
            val offhand = inventory.getItem(OFFHAND_SLOT)
            if (offhand != null && type.matches(offhand)) {
                val take = minOf(remaining, offhand.amount)
                offhand.amount -= take
                inventory.setItem(OFFHAND_SLOT, if (offhand.amount <= 0) null else offhand)
            }
        }
    }

    /** 把交易扣下的原料退回背包；背包放不下的部分掉落在玩家脚下，避免原料丢失。 */
    private fun returnItems(player: Player, vararg items: ItemStack?) {
        val inventory = player.inventory
        for (item in items) {
            if (item == null) continue
            val leftover = inventory.addItem(item.clone())
            for (stack in leftover.values) {
                player.world.dropItemNaturally(player.location, stack)
            }
        }
    }

    /** 当前背包能否完整放下 [item]（只统计主背包与副手，不含盔甲槽）。 */
    private fun canFit(inventory: PlayerInventory, item: ItemStack): Boolean {
        var capacity = 0L
        for (slot in 0..MAIN_INVENTORY_END) {
            capacity += slotCapacity(inventory.getItem(slot), item)
        }
        capacity += slotCapacity(inventory.getItem(OFFHAND_SLOT), item)
        return capacity >= item.amount
    }

    private fun slotCapacity(stack: ItemStack?, item: ItemStack): Long = when {
        stack == null || stack.type.isAir -> item.maxStackSize.toLong()
        stack.isSimilar(item) -> max(0, stack.maxStackSize - stack.amount).toLong()
        else -> 0L
    }

    // ---- 方块破坏 / 卸载时关闭已打开的界面 ----

    @EventHandler
    fun onBlockBreak(event: RebarBlockBreakEvent) {
        if (event.rebarBlock is TradingPostBlock) TradingPostGui.closeFor(event.block)
    }

    @EventHandler
    fun onBlockUnload(event: RebarBlockUnloadEvent) {
        if (event.rebarBlock is TradingPostBlock) TradingPostGui.closeFor(event.block)
    }

    // ---- 村民 / 交易变化时及时刷新已打开界面 ----

    @EventHandler
    fun onVillagerDeath(event: EntityDeathEvent) {
        if (event.entity is Villager) TradingPostGui.markWorldDirty(event.entity.world)
    }

    /** 村民被雷劈成女巫、僵尸村民被治愈等转换。 */
    @EventHandler
    fun onVillagerTransform(event: EntityTransformEvent) {
        if (event.entity is AbstractVillager || event.transformedEntity is AbstractVillager) {
            TradingPostGui.markWorldDirty(event.entity.world)
        }
    }

    @EventHandler
    fun onVillagerCareerChange(event: VillagerCareerChangeEvent) {
        TradingPostGui.markWorldDirty(event.entity.world)
    }

    @EventHandler
    fun onVillagerAcquireTrade(event: VillagerAcquireTradeEvent) {
        if (event.entity is Villager) TradingPostGui.markWorldDirty(event.entity.world)
    }

    @EventHandler
    fun onVillagerReplenishTrade(event: VillagerReplenishTradeEvent) {
        if (event.entity is Villager) TradingPostGui.markWorldDirty(event.entity.world)
    }

    /** 任意玩家与村民交易（包括直接村民界面）都会改变次数 / 需求 / 声望，刷新已打开界面。 */
    @EventHandler
    fun onPlayerTrade(event: PlayerTradeEvent) {
        val merchant = event.merchant
        if (merchant is Villager) TradingPostGui.markWorldDirty(merchant.world)
    }
}

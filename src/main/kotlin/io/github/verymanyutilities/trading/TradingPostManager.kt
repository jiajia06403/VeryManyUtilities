package io.github.verymanyutilities.trading

import com.destroystokyo.paper.entity.villager.ReputationType
import io.github.pylonmc.rebar.event.RebarBlockBreakEvent
import io.github.pylonmc.rebar.event.RebarBlockUnloadEvent
import io.papermc.paper.event.player.PlayerTradeEvent
import net.kyori.adventure.text.Component
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.Statistic
import org.bukkit.block.Block
import org.bukkit.entity.ExperienceOrb
import org.bukkit.entity.Player
import org.bukkit.entity.Villager
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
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
) {
    val key: TradeOfferKey get() = TradeOfferKey(villagerUuid, offerIndex)
    val soldOut: Boolean get() = uses >= maxUses
}

/**
 * 贸易站的核心逻辑：扫描附近原版村民、汇总交易、折算价格并执行交易。
 *
 * 交易完全复刻原版村民交易的关键语义：
 * - 第一原料数量 = 原价 + max(0, floor(原价 × demand × priceMultiplier)) + 声望折扣 + 英雄效果折扣，
 *   并限制在 `[1, 最大堆叠]`（对应 `Villager#updateSpecialPrices` 与 `MerchantOffer#getModifiedCostCount`）；
 * - 成交时消耗村民原报价的 `uses`、给予村民经验并检查升级（1→2 需 10、2→3 需 70、3→4 需 150、4→5 需 250），
 *   按原版生成经验球、播放村民音效与粒子；
 * - 触发 Paper 的 [PlayerTradeEvent]，其它插件可以像原版交易一样拦截。
 */
internal object TradingPostManager : Listener {

    /** 玩家与贸易站方块的最大交互距离（格）。 */
    private const val MAX_USE_DISTANCE = 8.0

    /** 主背包 0–35 格（含快捷栏）；36–39 为盔甲，40 为副手。 */
    private const val MAIN_INVENTORY_END = 35
    private const val OFFHAND_SLOT = 40

    /** 村民升级所需经验，索引为当前等级（1→2、2→3、3→4、4→5）。 */
    private val LEVEL_UP_XP = intArrayOf(0, 10, 70, 150, 250)

    // ---- 扫描与条目 ----

    /** 扫描贸易站周围可交易的原版村民，按距离由近到远、最多取配置上限。 */
    fun findVillagers(block: Block): List<Villager> {
        val settings = TradingPostConfig.settings
        val center = block.location.toCenterLocation()
        val radius = settings.radius
        return block.world.getNearbyEntities(center, radius, radius, radius)
            .filterIsInstance<Villager>()
            .filter(::isTradeable)
            .sortedBy { it.location.distanceSquared(center) }
            .take(settings.maxVillagers)
    }

    /** 有职业、成年且存活的村民才能交易（失业与傻子村民没有交易）。 */
    private fun isTradeable(villager: Villager): Boolean {
        if (villager.isDead || !villager.isValid) return false
        if (!villager.isAdult) return false
        val profession = villager.profession
        return profession != Villager.Profession.NONE && profession != Villager.Profession.NITWIT
    }

    /** 汇总 [player] 视角下 [block] 周围全部村民的交易条目（含折算后的价格与村民距离）。 */
    fun buildEntries(player: Player, block: Block): List<TradeEntry> {
        val entries = ArrayList<TradeEntry>()
        val center = block.location.toCenterLocation()
        for (villager in findVillagers(block)) {
            val recipes = runCatching { villager.recipes }.getOrNull() ?: continue
            val name = villagerName(villager)
            val level = villager.villagerLevel
            val experience = villager.villagerExperience
            val distance = villager.location.distance(center)
            for ((index, recipe) in recipes.withIndex()) {
                val ingredients = recipe.ingredients
                if (ingredients.isEmpty()) continue
                val baseCostA = ingredients[0]
                entries.add(
                    TradeEntry(
                        villagerUuid = villager.uniqueId,
                        offerIndex = index,
                        result = recipe.result,
                        baseCostA = baseCostA,
                        costA = adjustedCostA(recipe, villager, player),
                        costB = ingredients.getOrNull(1),
                        uses = recipe.uses,
                        maxUses = recipe.maxUses,
                        villagerName = name,
                        level = level,
                        villagerExperience = experience,
                        distance = distance,
                    )
                )
            }
        }
        return entries
    }

    /**
     * 交易后的刷新：重新读取村民报价以更新价格 / 次数 / 等级，但保持 [current] 中的原有顺序，
     * 避免交易后列表重新排序；村民升级解锁的新报价按默认顺序追加到末尾，失效条目被移除。
     */
    fun refreshEntries(player: Player, block: Block, current: List<TradeEntry>): List<TradeEntry> {
        val fresh = buildEntries(player, block)
        if (current.isEmpty()) return fresh
        val freshByKey = fresh.associateBy { it.key }
        val merged = ArrayList<TradeEntry>(fresh.size)
        val seen = HashSet<TradeOfferKey>()
        for (old in current) {
            val updated = freshByKey[old.key] ?: continue
            if (seen.add(old.key)) merged.add(updated)
        }
        for (entry in fresh) {
            if (seen.add(entry.key)) merged.add(entry)
        }
        return merged
    }

    /** 村民展示名：有自定义名时用自定义名，否则用职业名（`entity.minecraft.villager.<职业>`）。 */
    private fun villagerName(villager: Villager): Component =
        villager.customName()
            ?: Component.translatable("entity.minecraft.villager.${villager.profession.key.key}")

    // ---- 价格 ----

    /**
     * 计算 [player] 购买该报价第一原料时实际需要支付的数量（复刻原版 `MerchantOffer#getCostA`）。
     *
     * 原版把 `demand` 与 `specialPrice` 保存在报价对象上、由打开交易界面的玩家触发刷新；
     * 贸易站直接按玩家实时计算，避免沿用上一个打开村民界面的玩家留下的折扣。
     */
    fun adjustedCostA(recipe: MerchantRecipe, villager: Villager, player: Player): ItemStack {
        val base = recipe.ingredients[0]
        val baseCount = base.amount
        val demandAdjustment = max(0, floor((baseCount * recipe.demand).toFloat() * recipe.priceMultiplier).toInt())
        val special = specialPrice(recipe, villager, player)
        val count = (baseCount + demandAdjustment + special).coerceIn(1, base.maxStackSize)
        return base.clone().apply { amount = count }
    }

    /** 复刻 `Villager#updateSpecialPrices`：声望折扣（按价格倍率缩放）+ 英雄效果折扣。 */
    private fun specialPrice(recipe: MerchantRecipe, villager: Villager, player: Player): Int {
        if (recipe.shouldIgnoreDiscounts()) return 0
        var special = 0
        val reputation = reputation(villager, player)
        if (reputation != 0) {
            special -= floor(reputation.toFloat() * recipe.priceMultiplier).toInt()
        }
        val hero = player.getPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE)
        if (hero != null) {
            val discount = 0.3 + 0.0625 * hero.amplifier
            val baseCount = recipe.ingredients[0].amount
            special -= max(1, floor(discount * baseCount).toInt())
        }
        return special
    }

    /**
     * 玩家对村民的声望总值（复刻 `GossipContainer` 的加权求和）。
     * 权重与 `GossipType` 一致：major_negative -5 / minor_negative -1 / minor_positive 1 / major_positive 5 / trading 1。
     */
    private fun reputation(villager: Villager, player: Player): Int {
        val reputation = villager.getReputation(player.uniqueId)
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
        val villager = findVillagers(block).firstOrNull { it.uniqueId == entry.villagerUuid }
            ?: return TradeOutcome.VILLAGER_GONE
        val recipes = runCatching { villager.recipes }.getOrNull() ?: return TradeOutcome.CHANGED
        val recipe = recipes.getOrNull(entry.offerIndex) ?: return TradeOutcome.CHANGED
        if (!sameOffer(recipe, entry)) return TradeOutcome.CHANGED
        if (recipe.uses >= recipe.maxUses) return TradeOutcome.SOLD_OUT

        val costA = adjustedCostA(recipe, villager, player)
        val costB = recipe.ingredients.getOrNull(1)?.clone()
        val inventory = player.inventory
        if (!hasItems(inventory, costA, costB)) return TradeOutcome.NOT_ENOUGH_ITEMS

        val event = PlayerTradeEvent(player, villager, recipe, true, true)
        if (!event.callEvent()) return TradeOutcome.CANCELLED

        // 先扣除原料，再检查产物能否放入背包；放不下时把原料原样退回。
        removeItems(inventory, costA)
        if (costB != null) removeItems(inventory, costB)
        val result = recipe.result
        if (!canFit(inventory, result)) {
            inventory.addItem(costA.clone())
            if (costB != null) inventory.addItem(costB.clone())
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
        if (costA.isSimilar(costB)) return countItem(inventory, costA) >= costA.amount + costB.amount
        return hasItem(inventory, costB)
    }

    private fun hasItem(inventory: PlayerInventory, item: ItemStack): Boolean = countItem(inventory, item) >= item.amount

    private fun countItem(inventory: PlayerInventory, item: ItemStack): Int {
        var total = 0
        for (slot in 0..MAIN_INVENTORY_END) {
            val stack = inventory.getItem(slot) ?: continue
            if (stack.isSimilar(item)) total += stack.amount
        }
        val offhand = inventory.getItem(OFFHAND_SLOT)
        if (offhand != null && offhand.isSimilar(item)) total += offhand.amount
        return total
    }

    /** 从主背包（含快捷栏）与副手扣除 [item] 指定数量；调用前已确认数量充足。 */
    private fun removeItems(inventory: PlayerInventory, item: ItemStack) {
        var remaining = item.amount
        for (slot in 0..MAIN_INVENTORY_END) {
            if (remaining <= 0) return
            val stack = inventory.getItem(slot) ?: continue
            if (!stack.isSimilar(item)) continue
            val take = minOf(remaining, stack.amount)
            stack.amount -= take
            inventory.setItem(slot, if (stack.amount <= 0) null else stack)
            remaining -= take
        }
        if (remaining > 0) {
            val offhand = inventory.getItem(OFFHAND_SLOT)
            if (offhand != null && offhand.isSimilar(item)) {
                val take = minOf(remaining, offhand.amount)
                offhand.amount -= take
                inventory.setItem(OFFHAND_SLOT, if (offhand.amount <= 0) null else offhand)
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
}

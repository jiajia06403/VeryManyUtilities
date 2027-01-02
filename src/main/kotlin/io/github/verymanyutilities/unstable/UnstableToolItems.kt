package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.interfaces.BlockBreakRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.EntityAttackRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InventoryTickerRebarItem
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Ageable
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.AbstractSkeleton
import org.bukkit.entity.Cat
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Phantom
import org.bukkit.entity.Player
import org.bukkit.entity.Wither
import org.bukkit.entity.Zoglin
import org.bukkit.entity.Zombie
import org.bukkit.entity.ZombieVillager
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * 不稳定金属工具（含莫比乌斯锭变体）的统一构造与变体判定。
 *
 * 莫比乌斯变体是独立的 Rebar 物品 key（如 `mobius_healing_axe`），模板自带效率 X、
 * 莫比乌斯标记与对应的 TOOL 组件：这样指南的配方 / 用途页按 key 反查时，莫比乌斯锭的
 * 用途页只会列出莫比乌斯变体配方，变体工具的配方页也只会列出它自己的配方。
 *
 * 旧版产物（与普通工具共用 key，靠 PDC 标记或效率 >= 10 区分）仍按 [isMobius] 兼容。
 */
object UnstableTools {

    /** 莫比乌斯变体的效率附魔等级（ExU 的效率 X，超过原版上限 5）。 */
    const val MOBIUS_ENCHANT_LEVEL = 10

    /** 莫比乌斯毁灭之镐 / 侵蚀之铲的基础挖掘速度（等同钻石工具）。 */
    private const val MOBIUS_MINING_SPEED = 8.0f

    /** 普通工具 key -> 莫比乌斯变体物品 key。 */
    val MOBIUS_VARIANTS: Map<NamespacedKey, NamespacedKey> = mapOf(
        VmuKeys.HEALING_AXE to VmuKeys.MOBIUS_HEALING_AXE,
        VmuKeys.DESTRUCTION_PICKAXE to VmuKeys.MOBIUS_DESTRUCTION_PICKAXE,
        VmuKeys.EROSION_SHOVEL to VmuKeys.MOBIUS_EROSION_SHOVEL,
        VmuKeys.REVERSING_HOE to VmuKeys.MOBIUS_REVERSING_HOE,
    )

    /** 莫比乌斯变体附带效率 X 的工具（回溯之锄不附带魔）。 */
    private val MOBIUS_ENCHANTED_KEYS: Set<NamespacedKey> = setOf(
        VmuKeys.MOBIUS_HEALING_AXE,
        VmuKeys.MOBIUS_DESTRUCTION_PICKAXE,
        VmuKeys.MOBIUS_EROSION_SHOVEL,
    )

    /** 普通工具对应的莫比乌斯变体 key；非变体工具返回 null。 */
    fun mobiusKey(baseKey: NamespacedKey): NamespacedKey? = MOBIUS_VARIANTS[baseKey]

    /** 直接取注册模板（普通工具与莫比乌斯变体都适用）。 */
    fun normalStack(key: NamespacedKey): ItemStack? =
        RebarRegistry.ITEMS[key]?.createNewItemStack()

    /**
     * 构造莫比乌斯变体的注册模板（注册、配方结果、指南展示 / 发放统一用它）。
     *
     * 模板预置：无限耐久、附魔光效、PDC 莫比乌斯标记；治愈之斧 / 毁灭之镐 / 侵蚀之铲附带效率 X，
     * 毁灭之镐 / 侵蚀之铲 TOOL 速度 8.0f（钻石级），回溯之锄 hoe(8.0f, 0) 无额外附魔。
     */
    fun mobiusTemplate(key: NamespacedKey): ItemStack {
        val material = when (key) {
            VmuKeys.MOBIUS_HEALING_AXE -> Material.DIAMOND_AXE
            VmuKeys.MOBIUS_DESTRUCTION_PICKAXE -> Material.DIAMOND_PICKAXE
            VmuKeys.MOBIUS_EROSION_SHOVEL -> Material.DIAMOND_SHOVEL
            VmuKeys.MOBIUS_REVERSING_HOE -> Material.DIAMOND_HOE
            else -> throw IllegalArgumentException("not a mobius tool key: $key")
        }
        val builder = ItemStackBuilder.rebar(material, key)
            .set(DataComponentTypes.UNBREAKABLE)
            .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
        when (key) {
            VmuKeys.MOBIUS_DESTRUCTION_PICKAXE -> builder.pickaxe(MOBIUS_MINING_SPEED, 0)
            VmuKeys.MOBIUS_EROSION_SHOVEL -> builder.shovel(MOBIUS_MINING_SPEED, 0)
            VmuKeys.MOBIUS_REVERSING_HOE -> builder.hoe(MOBIUS_MINING_SPEED, 0)
        }
        val stack = builder.build()
        if (key in MOBIUS_ENCHANTED_KEYS) {
            stack.addUnsafeEnchantment(Enchantment.EFFICIENCY, MOBIUS_ENCHANT_LEVEL)
        }
        stack.editPersistentDataContainer { pdc ->
            pdc.set(VmuKeys.MOBIUS_TOOL, PersistentDataType.BYTE, 1)
        }
        return stack
    }

    /** 是否为指定工具（普通 key、莫比乌斯变体 key 或旧版共用 key 的产物）。 */
    fun isTool(stack: ItemStack?, baseKey: NamespacedKey): Boolean =
        RebarItem.isRebarItem(stack, baseKey) ||
            mobiusKey(baseKey)?.let { RebarItem.isRebarItem(stack, it) } == true

    /**
     * 是否为莫比乌斯产物：莫比乌斯变体 key 恒为 true；旧版共用 key 的产物则看
     * PDC 标记或效率等级 >= 10。
     */
    fun isMobius(stack: ItemStack?): Boolean {
        if (stack == null || stack.isEmpty) return false
        if (MOBIUS_VARIANTS.values.any { RebarItem.isRebarItem(stack, it) }) return true
        val marked = stack.persistentDataContainer.get(VmuKeys.MOBIUS_TOOL, PersistentDataType.BYTE) == 1.toByte()
        return marked || stack.getEnchantmentLevel(Enchantment.EFFICIENCY) >= MOBIUS_ENCHANT_LEVEL
    }

    /**
     * 兼容旧版莫比乌斯毁灭之镐 / 侵蚀之铲：旧产物 TOOL 组件仍是普通模板速度 40 / 24。
     * 若仍高于 8.0f 则克隆后改写为对应钻石工具速度并写回主手槽（best effort）。
     */
    fun normalizeLegacyMobiusTool(player: Player, baseKey: NamespacedKey) {
        val hand = player.inventory.itemInMainHand
        if (!RebarItem.isRebarItem(hand, baseKey) || !isMobius(hand)) return
        val tool = hand.getData(DataComponentTypes.TOOL) ?: return
        val needsNormalize = tool.rules().any { (it.speed() ?: 0.0f) > MOBIUS_MINING_SPEED }
        if (!needsNormalize) return
        val fixed = hand.clone()
        when (baseKey) {
            VmuKeys.DESTRUCTION_PICKAXE -> ItemStackBuilder.of(fixed).pickaxe(MOBIUS_MINING_SPEED, 0)
            VmuKeys.EROSION_SHOVEL -> ItemStackBuilder.of(fixed).shovel(MOBIUS_MINING_SPEED, 0)
            else -> return
        }
        player.inventory.setItemInMainHand(fixed)
    }
}

/**
 * 复苏之斧（Healing Axe）：手持缓慢回复饥饿值；打亡灵有加成但自身受伤一半；
 * 打僵尸村民直接治愈；打其他非亡灵生物（猫除外）不造成伤害并给予生命恢复粒子。
 */
class HealingAxeItem(stack: ItemStack) : RebarItem(stack), InventoryTickerRebarItem, EntityAttackRebarItemHandler {

    override val baseTickInterval: Long = 20L

    override fun onTick(player: Player) {
        val main = player.inventory.itemInMainHand
        val off = player.inventory.itemInOffHand
        if (!UnstableTools.isTool(main, VmuKeys.HEALING_AXE) && !UnstableTools.isTool(off, VmuKeys.HEALING_AXE)) return
        if (player.gameMode == GameMode.SPECTATOR) return
        if (player.foodLevel < 20) player.foodLevel = (player.foodLevel + 1).coerceAtMost(20)
    }

    override fun onDamageEntity(event: EntityDamageByEntityEvent, priority: EventPriority) {
        val target = event.entity as? LivingEntity ?: return
        val player = event.damageSource.causingEntity as? Player ?: return
        if (target is Cat) return

        if (target is ZombieVillager) {
            event.isCancelled = true
            target.conversionTime = 1
            return
        }
        if (isUndead(target)) {
            // 攻击加成为原伤害的 1.5 倍，自身承受一半相应伤害。
            val bonus = event.damage * 0.5
            event.damage = event.damage + bonus
            if (player.gameMode != GameMode.CREATIVE) {
                player.damage(bonus / 2.0)
            }
            return
        }
        // 非亡灵生物不受伤，改给予生命恢复粒子。
        event.isCancelled = true
        target.world.spawnParticle(Particle.HEART, target.location.add(0.0, target.height + 0.4, 0.0), 3, 0.25, 0.25, 0.25, 0.0)
    }

    private fun isUndead(entity: LivingEntity): Boolean =
        entity is Zombie || entity is AbstractSkeleton || entity is Wither || entity is Phantom || entity is Zoglin
}

/** 毁灭之镐（Destruction Pickaxe）：普通版挖石头极快、其他约等于手挖且不掉落；莫比乌斯版等同附魔钻石镐、正常掉落。 */
class DestructionPickaxeItem(stack: ItemStack) : RebarItem(stack), BlockBreakRebarItemHandler {

    override fun onDamageBlock(event: BlockDamageEvent, priority: EventPriority) {
        if (UnstableTools.isMobius(event.itemInHand)) {
            UnstableTools.normalizeLegacyMobiusTool(event.player, VmuKeys.DESTRUCTION_PICKAXE)
            return
        }
        if (isStoneLike(event.block)) event.instaBreak = true
    }

    override fun onBreakBlock(event: BlockBreakEvent, priority: EventPriority) {
        if (UnstableTools.isMobius(event.player.inventory.itemInMainHand)) return
        event.isDropItems = false
    }

    private fun isStoneLike(block: Block): Boolean {
        val name = block.type.name
        return name.contains("STONE") || name.contains("COBBLE") || name.contains("DEEPSLATE") ||
            name.contains("GRANITE") || name.contains("DIORITE") || name.contains("ANDESITE") ||
            name.contains("TUFF") || name.contains("NETHERRACK") || name.contains("BASALT") ||
            name.contains("BLACKSTONE") || name.contains("OBSIDIAN") ||
            name.contains("ORE") || name.contains("BRICK") || name.contains("TERRACOTTA")
    }
}

/** 侵蚀之铲（Erosion Shovel）：普通版瞬挖软方块并连锁消除上方沙 / 沙砾且不掉落；莫比乌斯版等同附魔钻石铲、正常掉落。 */
class ErosionShovelItem(stack: ItemStack) : RebarItem(stack), BlockBreakRebarItemHandler {

    override fun onDamageBlock(event: BlockDamageEvent, priority: EventPriority) {
        if (UnstableTools.isMobius(event.itemInHand)) {
            UnstableTools.normalizeLegacyMobiusTool(event.player, VmuKeys.EROSION_SHOVEL)
            return
        }
        if (event.block.type in SOFT_BLOCKS) event.instaBreak = true
    }

    override fun onBreakBlock(event: BlockBreakEvent, priority: EventPriority) {
        if (UnstableTools.isMobius(event.player.inventory.itemInMainHand)) return
        event.isDropItems = false
        // 连锁消除上方一列的沙子 / 沙砾。
        var above = event.block.getRelative(BlockFace.UP)
        var guard = 0
        while (guard < 32 && (above.type == Material.SAND || above.type == Material.GRAVEL ||
                above.type == Material.RED_SAND || above.type == Material.SUSPICIOUS_SAND)
        ) {
            above.type = Material.AIR
            above = above.getRelative(BlockFace.UP)
            guard++
        }
    }

    companion object {
        private val SOFT_BLOCKS = setOf(
            Material.DIRT, Material.GRASS_BLOCK, Material.COARSE_DIRT, Material.ROOTED_DIRT,
            Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.CLAY, Material.SOUL_SAND,
            Material.SOUL_SOIL, Material.FARMLAND, Material.MUD, Material.GLOWSTONE, Material.POWDER_SNOW,
            Material.SUSPICIOUS_SAND, Material.SUSPICIOUS_GRAVEL, Material.SNOW_BLOCK,
        )
    }
}

/** 回溯之锄（Reversing Hoe）：耕地→泥土、泥土→草方块、圆石→石头、成熟作物→未成熟。 */
class ReversingHoeItem(stack: ItemStack) : RebarItem(stack), InteractRebarItemHandler {

    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        val block = event.clickedBlock ?: return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val player = event.player

        val converted = reverse(block)
        if (!converted && !reverseCrop(block)) return

        event.setUseInteractedBlock(Event.Result.DENY)
        event.setUseItemInHand(Event.Result.DENY)
        if (converted) {
            block.world.playSound(block.location, Sound.ITEM_SHOVEL_FLATTEN, SoundCategory.BLOCKS, 0.8f, 0.9f)
        } else {
            block.world.playSound(block.location, Sound.ITEM_CROP_PLANT, SoundCategory.BLOCKS, 0.8f, 0.8f)
        }
        if (player.gameMode == GameMode.SURVIVAL) player.swingHand(EquipmentSlot.HAND)
    }

    private fun reverse(block: Block): Boolean {
        val target = when (block.type) {
            Material.FARMLAND -> Material.DIRT
            Material.DIRT -> Material.GRASS_BLOCK
            Material.COBBLESTONE -> Material.STONE
            Material.COBBLED_DEEPSLATE -> Material.DEEPSLATE
            else -> return false
        }
        block.type = target
        return true
    }

    private fun reverseCrop(block: Block): Boolean {
        val ageable = block.blockData as? Ageable ?: return false
        if (ageable.age <= 0 || ageable.age < ageable.maximumAge) return false
        ageable.age = 0
        block.blockData = ageable
        return true
    }
}

/** 天域之剑（Etheric Sword）：魔法伤害无视护甲；攻击不消耗耐久。 */
class EthericSwordItem(stack: ItemStack) : RebarItem(stack), EntityAttackRebarItemHandler {

    companion object {
        /** 防止取消原伤害后手动施加魔法伤害时再次进入本处理器造成递归。 */
        private val processing = HashSet<java.util.UUID>()
    }

    override fun onDamageEntity(event: EntityDamageByEntityEvent, priority: EventPriority) {
        val target = event.entity as? LivingEntity ?: return
        val player = event.damageSource.causingEntity as? Player ?: return
        if (target.uniqueId in processing) return
        event.isCancelled = true
        val source = DamageSource.builder(DamageType.MAGIC)
            .withCausingEntity(player)
            .withDirectEntity(player)
            .build()
        processing.add(target.uniqueId)
        try {
            target.damage(event.damage, source)
        } finally {
            processing.remove(target.uniqueId)
        }
    }
}

/**
 * 鬼哭（Kikoku）：莫比乌斯锭合成的天域之剑变体（ExU 1.7.10）。
 *
 * 每次命中依次结算三段伤害：
 * - 7 点物理伤害：走原版结算（受护甲 / 附魔影响）；
 * - 4 点破甲伤害：魔法伤害，无视护甲；
 * - 2 点神圣伤害：等同虚空伤害，无视护甲 / 抗性 / 无敌帧，且可伤害创造模式玩家。
 * 攻击不消耗耐久（工具本身无限耐久），额外两段伤害不会叠加击退。
 */
class KikokuItem(stack: ItemStack) : RebarItem(stack), EntityAttackRebarItemHandler {

    companion object {
        /** 防止取消原伤害后手动施加各段伤害时再次进入本处理器造成递归。 */
        private val processing = HashSet<java.util.UUID>()
        private const val ARMOR_PIERCING_DAMAGE = 4.0
        private const val DIVINE_DAMAGE = 2.0
    }

    override fun onPreAttack(event: PrePlayerAttackEntityEvent, priority: EventPriority) {
        if (!event.willAttack()) return
        // 创造模式玩家免疫普通攻击事件，由神圣伤害（虚空伤害）单独结算。
        val target = event.attacked as? Player ?: return
        if (target.gameMode != GameMode.CREATIVE || target.uniqueId in processing) return
        processing.add(target.uniqueId)
        try {
            applyExtraDamage(target, event.player, DIVINE_DAMAGE, DamageType.OUT_OF_WORLD)
        } finally {
            processing.remove(target.uniqueId)
        }
    }

    override fun onDamageEntity(event: EntityDamageByEntityEvent, priority: EventPriority) {
        val target = event.entity as? LivingEntity ?: return
        val player = event.damageSource.causingEntity as? Player ?: return
        if (target.uniqueId in processing) return

        val baseDamage = event.damage
        val originalSource = event.damageSource
        event.isCancelled = true

        processing.add(target.uniqueId)
        try {
            target.noDamageTicks = 0
            target.damage(baseDamage, originalSource)
            // 记录原版物理伤害产生的击退，额外伤害结算期间不重复击退。
            val knockback = target.velocity.clone()
            applyExtraDamage(target, player, ARMOR_PIERCING_DAMAGE, DamageType.MAGIC)
            applyExtraDamage(target, player, DIVINE_DAMAGE, DamageType.OUT_OF_WORLD)
            if (target.isValid) target.velocity = knockback
        } finally {
            processing.remove(target.uniqueId)
        }
    }

    private fun applyExtraDamage(target: LivingEntity, player: Player, amount: Double, type: DamageType) {
        if (target.isDead || !target.isValid) return
        val source = DamageSource.builder(type)
            .withCausingEntity(player)
            .withDirectEntity(player)
            .withDamageLocation(target.location)
            .build()
        target.noDamageTicks = 0
        target.damage(amount, source)
    }
}

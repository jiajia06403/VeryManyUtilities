package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.interfaces.BlockBreakRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.EntityAttackRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InventoryTickerRebarItem
import io.github.verymanyutilities.VmuKeys
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Ageable
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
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
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * 复苏之斧（Healing Axe）：手持缓慢回复饥饿值；打亡灵有加成但自身受伤一半；
 * 打僵尸村民直接治愈；打其他非亡灵生物（猫除外）不造成伤害并给予生命恢复粒子。
 */
class HealingAxeItem(stack: ItemStack) : RebarItem(stack), InventoryTickerRebarItem, EntityAttackRebarItemHandler {

    override val baseTickInterval: Long = 20L

    override fun onTick(player: Player) {
        val main = player.inventory.itemInMainHand
        val off = player.inventory.itemInOffHand
        if (!RebarItem.isRebarItem(main, VmuKeys.HEALING_AXE) && !RebarItem.isRebarItem(off, VmuKeys.HEALING_AXE)) return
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

/** 毁灭之镐（Destruction Pickaxe）：挖石头极快，其他约等于手挖；挖掘不掉落任何物品。 */
class DestructionPickaxeItem(stack: ItemStack) : RebarItem(stack), BlockBreakRebarItemHandler {

    override fun onDamageBlock(event: BlockDamageEvent, priority: EventPriority) {
        if (isStoneLike(event.block)) event.instaBreak = true
    }

    override fun onBreakBlock(event: BlockBreakEvent, priority: EventPriority) {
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

/** 侵蚀之铲（Erosion Shovel）：快速挖掘软方块并连带消除上方沙 / 沙砾；不掉落。 */
class ErosionShovelItem(stack: ItemStack) : RebarItem(stack), BlockBreakRebarItemHandler {

    override fun onDamageBlock(event: BlockDamageEvent, priority: EventPriority) {
        if (event.block.type in SOFT_BLOCKS) event.instaBreak = true
    }

    override fun onBreakBlock(event: BlockBreakEvent, priority: EventPriority) {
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

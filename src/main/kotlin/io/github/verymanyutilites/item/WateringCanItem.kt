package io.github.verymanyutilites.item

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.interfaces.EntityInteractRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import io.github.verymanyutilites.VmuConfig
import io.github.verymanyutilites.VmuConfig.WateringCanSettings
import io.github.verymanyutilites.VmuKeys
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Ageable
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Waterlogged
import org.bukkit.block.data.type.Farmland
import org.bukkit.entity.Enderman
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.concurrent.ThreadLocalRandom

/**
 * 洒水壶 / 强化洒水壶。
 *
 * 普通洒水壶：
 *  - 右键水源装水（不消耗水源，也不消耗桶）；
 *  - 右键地面/作物时滋润 3×3 耕地并给作物追加随机刻；
 *  - 每次成功浇水按概率消耗 1 格水；
 *  - 可扑灭火焰、在自身着火时耗尽全部水灭火、淋湿末影人且不激怒/不瞬移。
 *
 * 强化洒水壶复用同一套逻辑，配置为无限水、5×5 范围、更高随机刻次数。
 * 物品水量存于物品 PDC，经 [getPlaceholders] 与语言文件里的 `%water_display%` 实时显示。
 */
class WateringCanItem(stack: ItemStack) : RebarItem(stack),
    InteractRebarItemHandler,
    EntityInteractRebarItemHandler {

    /** 强化洒水壶：无限水、不可装水。 */
    private val isInfinite: Boolean
        get() = key == VmuKeys.WATERING_CAN_REINFORCED

    private val settings: WateringCanSettings
        get() = if (isInfinite) VmuConfig.wateringCanReinforced else VmuConfig.wateringCan

    private fun waterIn(stack: ItemStack): Int =
        (stack.persistentDataContainer.get(VmuKeys.WATER, PersistentDataType.INTEGER) ?: 0)
            .coerceIn(0, settings.capacity)

    private fun hasWater(stack: ItemStack): Boolean =
        isInfinite || waterIn(stack) > 0

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = this.settings
        val waterDisplay = if (isInfinite) {
            Component.text("∞")
        } else {
            Component.text("${waterIn(stack).coerceAtMost(settings.capacity)} / ${settings.capacity}")
        }
        return listOf(
            RebarArgument.of("water_display", waterDisplay),
            RebarArgument.of("capacity", settings.capacity),
            RebarArgument.of("radius", settings.radius * 2 + 1),
        )
    }

    // ---- 对空气 / 方块右键 ----

    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        // PlayerInteractEvent 的 isCancelled() 在右键空气时默认为 true（useInteractedBlock == DENY），
        // 因此只看 useItemInHand() 是否已被禁止。
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick ||
            event.useItemInHand() == Event.Result.DENY
        ) return
        val player = event.player
        val held = player.inventory.getItem(EquipmentSlot.HAND) ?: return

        // 洒水壶的所有右键都归自己处理，阻止原版交互（例如 WATER_BUCKET 材质强化壶倒水）。
        event.setUseItemInHand(Event.Result.DENY)
        event.setUseInteractedBlock(Event.Result.DENY)

        if (player.fireTicks > 0) {
            if (hasWater(held)) {
                extinguishPlayer(player, held)
            } else {
                sendActionBar(player, "watering_can.empty")
            }
            return
        }

        val clicked = event.clickedBlock ?: return
        if (isWaterSource(clicked)) {
            refill(player, held, clicked)
            return
        }

        val center = wateringCenter(clicked, event.blockFace) ?: return
        waterArea(player, held, center)
    }

    private fun isWaterSource(block: Block): Boolean {
        if (block.type == Material.WATER) return true
        val data = block.blockData
        return data is Waterlogged && data.isWaterlogged
    }

    private fun refill(player: Player, held: ItemStack, source: Block) {
        val settings = this.settings
        if (isInfinite) return

        val current = waterIn(held)
        if (current >= settings.capacity) {
            sendActionBar(player, "watering_can.already_full")
            return
        }

        writeWater(player, held, settings.capacity)
        sendActionBar(player, "watering_can.filled", RebarArgument.of("capacity", settings.capacity))

        val center = source.location.add(0.5, 0.8, 0.5)
        source.world.spawnParticle(Particle.SPLASH, center, 14, 0.35, 0.15, 0.35, 0.0)
        source.world.playSound(center, Sound.ITEM_BUCKET_FILL, SoundCategory.BLOCKS, 0.7f, 1.15f)
        player.swingHand(EquipmentSlot.HAND)
    }

    /**
     * 确定浇水区域中心：
     *  - 点在作物/耕地/地面等「可浇灌表面」上时，以被点方块为中心（垂直扫描会覆盖其上一格的作物与下一格的耕地）；
     *  - 点在其它方块上时，取其被点击的面相邻的那一格。
     */
    private fun wateringCenter(clicked: Block, face: BlockFace?): Block? {
        val type = clicked.type
        if (isWaterableSurface(clicked, type)) return clicked
        return if (face != null) clicked.getRelative(face) else null
    }

    private fun isWaterableSurface(block: Block, type: Material): Boolean {
        if (type == Material.FARMLAND || type == Material.DIRT || type == Material.GRASS_BLOCK ||
            type == Material.MYCELIUM || type == Material.SOUL_SOIL || type == Material.MUD
        ) {
            return true
        }
        val data = block.blockData
        return data is Ageable || data is Farmland || type in EXTRA_GROWABLE || type in SPREADABLE ||
            type == Material.FIRE || type == Material.SOUL_FIRE
    }

    private fun waterArea(player: Player, held: ItemStack, center: Block) {
        val settings = this.settings
        if (!hasWater(held)) {
            sendActionBar(player, "watering_can.empty")
            return
        }

        val world = center.world
        val radius = settings.radius
        var affected = 0

        // 垂直范围为中心格上下各一格：覆盖「耕地 → 作物」两层以及被点方块本身。
        for (dy in -1..1) {
            val y = center.y + dy
            if (y < world.minHeight || y >= world.maxHeight) continue
            for (dx in -radius..radius) {
                for (dz in -radius..radius) {
                    val block = world.getBlockAt(center.x + dx, y, center.z + dz)
                    if (!world.isChunkLoaded(block.x shr 4, block.z shr 4)) continue
                    val data = block.blockData

                    if (block.type == Material.FIRE || block.type == Material.SOUL_FIRE) {
                        block.setType(Material.AIR, false)
                        affected++
                        continue
                    }

                    if (data is Farmland) {
                        if (data.moisture < data.maximumMoisture) {
                            data.moisture = data.maximumMoisture
                            block.setBlockData(data, false)
                            affected++
                        }
                    }

                    if (isGrowthCandidate(block.type, data)) {
                        repeat(settings.growthTicks) { block.randomTick() }
                        affected++
                    }
                }
            }
        }

        if (affected == 0) {
            sendActionBar(player, "watering_can.no_target")
            return
        }

        val particleY = center.y + 0.8
        world.spawnParticle(
            Particle.SPLASH,
            center.x + 0.5, particleY, center.z + 0.5,
            16 + radius * 12,
            radius + 0.35, 0.3 + settings.growthTicks * 0.05, radius + 0.35,
            0.0,
        )
        world.playSound(
            center.location.add(0.5, 0.5, 0.5),
            Sound.ENTITY_GENERIC_SPLASH,
            SoundCategory.BLOCKS,
            0.55f,
            1.0f + radius * 0.12f,
        )
        player.swingHand(EquipmentSlot.HAND)

        // 只有真的浇到了东西才消耗水量。
        if (!isInfinite) {
            val before = waterIn(held)
            if (settings.useChance > 0.0 && ThreadLocalRandom.current().nextDouble() < settings.useChance) {
                val after = (before - 1).coerceAtLeast(0)
                writeWater(player, held, after)
                if (after == 0) sendActionBar(player, "watering_can.used_up")
            }
        }
    }

    private fun isGrowthCandidate(type: Material, data: BlockData): Boolean = when {
        data is Ageable -> data.age < data.maximumAge
        else -> type in EXTRA_GROWABLE || type in SPREADABLE
    }

    // ---- 对实体右键：淋湿末影人 ----

    override fun onInteractWithEntity(event: PlayerInteractAtEntityEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND || event.isCancelled) return
        val enderman = event.rightClicked as? Enderman ?: return
        if (enderman.isDead) return

        event.isCancelled = true
        val player = event.player
        val held = player.inventory.getItem(EquipmentSlot.HAND) ?: return
        if (!hasWater(held)) {
            sendActionBar(player, "watering_can.empty")
            return
        }

        // 直接改生命值：不产生带攻击者的伤害来源，所以末影人不会激怒也不会瞬移。
        val before = enderman.health
        val after = before - 1.0
        if (after <= 0.0) {
            enderman.health = 0.0
        } else {
            enderman.health = after
        }
        enderman.fireTicks = 0

        val center = enderman.location.add(0.0, enderman.height * 0.6, 0.0)
        enderman.world.spawnParticle(Particle.SPLASH, center, 20, 0.35, 0.5, 0.35, 0.0)
        enderman.world.playSound(center, Sound.ENTITY_ENDERMAN_HURT, SoundCategory.HOSTILE, 0.55f, 1.25f)

        consumeAfterAction(player, held)
    }

    // ---- 玩家着火 ----

    private fun extinguishPlayer(player: Player, held: ItemStack) {
        player.fireTicks = 0
        val settings = this.settings
        if (isInfinite) {
            sendActionBar(player, "watering_can.fire_extinguished")
        } else {
            writeWater(player, held, 0)
            sendActionBar(player, "watering_can.fire_extinguished_empty")
        }

        val center = player.location.add(0.0, 1.0, 0.0)
        player.world.spawnParticle(Particle.SPLASH, center, 28, 0.45, 0.7, 0.45, 0.0)
        player.world.playSound(player.location, Sound.ENTITY_GENERIC_EXTINGUISH_FIRE, SoundCategory.PLAYERS, 0.8f, 1.0f)
        player.swingHand(EquipmentSlot.HAND)
    }

    // ---- 水量读写 ----

    private fun consumeAfterAction(player: Player, held: ItemStack) {
        val settings = this.settings
        if (isInfinite) return
        val before = waterIn(held)
        if (settings.useChance > 0.0 && ThreadLocalRandom.current().nextDouble() < settings.useChance) {
            val after = (before - 1).coerceAtLeast(0)
            writeWater(player, held, after)
            if (after == 0) sendActionBar(player, "watering_can.used_up")
        }
    }

    private fun writeWater(player: Player, held: ItemStack, value: Int) {
        val clamped = value.coerceIn(0, settings.capacity)
        held.editPersistentDataContainer { pdc ->
            pdc.set(VmuKeys.WATER, PersistentDataType.INTEGER, clamped)
        }
        // 主动回写主手，触发 slot 同步，让 `%water_display%` 的 lore 占位符立即刷新。
        player.inventory.setItem(EquipmentSlot.HAND, held)
    }

    private fun sendActionBar(player: Player, key: String, vararg args: RebarArgument) {
        player.sendActionBar(Component.translatable("verymanyutilites.message.$key", *args))
    }

    companion object {
        /** 原版未实现 Ageable、但可以靠随机刻生长的植物。 */
        private val EXTRA_GROWABLE: Set<Material> = setOf(
            Material.SUGAR_CANE,
            Material.CACTUS,
            Material.BAMBOO,
            Material.BAMBOO_SAPLING,
            Material.KELP,
            Material.KELP_PLANT,
            Material.TWISTING_VINES,
            Material.TWISTING_VINES_PLANT,
            Material.WEEPING_VINES,
            Material.WEEPING_VINES_PLANT,
            Material.CAVE_VINES,
            Material.CAVE_VINES_PLANT,
            Material.CHORUS_FLOWER,
            Material.CHORUS_PLANT,
            Material.POINTED_DRIPSTONE,
        )

        /** 给草方块 / 菌丝追加随机刻，让浇水也能促进蔓延与长草。 */
        private val SPREADABLE: Set<Material> = setOf(
            Material.GRASS_BLOCK,
            Material.MYCELIUM,
        )
    }
}

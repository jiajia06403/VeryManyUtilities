package io.github.verymanyutilities.lasso

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Boss
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.util.logging.Level

/**
 * 诅咒套索的灵魂吸收：玩家击杀敌对生物时，把死亡生物的灵魂吸进快捷栏里第一个空的诅咒套索。
 *
 * 规则（对齐 mcmod 页面描述与 ExU2 源码里被注释掉的 `cursedLassoAbsorb` 思路）：
 * - 击杀者必须是玩家（`entity.killer`，弓箭 / 三叉戟等远程击杀也算）；
 * - 死亡生物必须是敌对生物（`Monster` / `Enemy`），排除玩家与盔甲架，且不能是 Boss（末影龙、凋灵等）；
 * - 只看快捷栏 0..8：第一个「空的诅咒套索」（没有 `LASSO_ENTITY`）会被写入快照与 `CURSED_LASSO_SOUL=1`；
 *   已有内容 / 灵魂的套索跳过，找不到空套索则不做任何事；
 * - 写入的灵魂套索只能潜行 + 右键方块「释放灵魂」（见 [CursedLassoItem]），不会在释放时生成实体。
 *
 * 死亡事件里对刚死亡的实体调用 `createSnapshot()`：快照只用于 lore 展示生物类型与持久化「灵魂」状态，
 * 不会用于生成实体（灵魂释放只清空套索），因此快照里的 `Health = 0` 不影响任何行为；
 * 若序列化失败则退回只含实体 ID 的最小 SNBT，不依赖死亡实体的完整 NBT。
 */
object CursedLassoListener : Listener {

    /** 快捷栏槽位范围（含两端）：`Inventory.getItem(0..8)` 即快捷栏。 */
    private const val HOTBAR_FIRST = 0
    private const val HOTBAR_LAST = 8

    fun initialize(plugin: Plugin) {
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onEntityDeath(event: EntityDeathEvent) {
        if (!CursedLassoConfig.settings.soulCapture) return

        val entity = event.entity
        if (entity is Player || entity is ArmorStand) return
        if (!CursedLassoItem.isHostile(entity)) return
        // 只吸收非 Boss 的敌对生物（末影龙、凋灵、监守者等 Boss 不吸收）。
        if (entity is Boss) return

        val killer = entity.killer ?: return
        val slot = findEmptyLassoSlot(killer) ?: return
        val lasso = killer.inventory.getItem(slot)?.clone() ?: return
        // 防御性复核：槽位里必须仍是一枚空的诅咒套索。
        if (!CursedLassoItem.isCursedLasso(lasso) || CursedLassoItem.hasEntity(lasso)) return

        val typeId = entity.type.key.toString()
        // 尽量为刚死亡的实体拍一份真实快照（只用于 lore 展示与「已装内容」标记，灵魂释放不会生成实体）；
        // 若死亡瞬间无法生成快照，退回到只含实体 ID 的最小 SNBT，保证「灵魂进入套索」仍然生效。
        val nbt = try {
            entity.createSnapshot()?.getAsString()?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            logWarning("吸收 ${entity.type.key} 的灵魂时创建实体快照失败，改用最小快照", e)
            null
        } ?: "{id:\"$typeId\"}"

        val nameText = entity.customName()
            ?.let { PlainTextComponentSerializer.plainText().serialize(it) }
            ?.takeIf { it.isNotBlank() }

        CursedLassoItem.writeCaptured(lasso, nbt, typeId, nameText, soul = true)
        // 更新快捷栏对应槽位，保证客户端看到新的 lore 与光效。
        killer.inventory.setItem(slot, lasso)

        val effectLocation = entity.location.clone().add(0.0, entity.height / 2.0, 0.0)
        val world = entity.world
        world.spawnParticle(Particle.SOUL, effectLocation, 20, 0.3, 0.4, 0.3, 0.03)
        world.playSound(killer.location, Sound.PARTICLE_SOUL_ESCAPE, SoundCategory.PLAYERS, 1.0f, 0.8f)
        killer.sendActionBar(
            CursedLassoItem.message(killer, "soul_entered", RebarArgument.of("mob", CursedLassoItem.entityName(typeId)))
        )
    }

    /** 快捷栏（0..8）中第一个空的诅咒套索所在槽位；没有则返回 null。 */
    private fun findEmptyLassoSlot(player: Player): Int? {
        val inventory = player.inventory
        for (slot in HOTBAR_FIRST..HOTBAR_LAST) {
            val stack: ItemStack = inventory.getItem(slot) ?: continue
            if (CursedLassoItem.isCursedLasso(stack) && !CursedLassoItem.hasEntity(stack)) return slot
        }
        return null
    }

    private fun logWarning(message: String, e: Exception? = null) {
        val logger = VeryManyUtilitiesAddon.instance.logger
        if (e != null) logger.log(Level.WARNING, "[CursedLasso] $message", e) else logger.warning("[CursedLasso] $message")
    }
}

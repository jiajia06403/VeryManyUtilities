package io.github.verymanyutilities.lasso

import io.github.pylonmc.rebar.event.api.annotation.MultiHandler
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.interfaces.EntityInteractRebarItemHandler
import io.github.pylonmc.rebar.item.interfaces.InteractRebarItemHandler
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemLore
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Difficulty
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.Tag
import org.bukkit.attribute.Attribute
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Boss
import org.bukkit.entity.Enemy
import org.bukkit.entity.Entity
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Monster
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.logging.Level
import kotlin.math.floor

/**
 * 诅咒套索（Cursed Lasso，ExU2）。
 *
 * 与 [GoldenLassoItem] 共用同一套「实体快照存进物品 PDC」的机制（`LASSO_ENTITY` / `LASSO_ENTITY_TYPE` /
 * `LASSO_NAME` / `LASSO_NAMED`），但只能捕捉敌对生物，并多了一种「灵魂」状态：
 *
 * - 空套索：只有 `item.cursed_lasso.lore` 的静态提示；
 * - 捕捉的敌对生物（`CURSED_LASSO_SOUL` 未置位）：主手右键方块放出实体，并给该实体写入
 *   `CURSED_LASSO_RELEASED=1`，之后它不能再被诅咒套索捕捉；
 * - 灵魂（`CURSED_LASSO_SOUL=1`，击杀敌对生物时由 [CursedLassoListener] 写入）：普通右键方块不能放出，
 *   只能潜行 + 右键任意方块「释放灵魂」（仅清空套索，不生成实体），对应 ExU2 `NBT_ANIMAL_NOPLACE` 分支。
 *
 * 捕捉规则对齐 ExU2 `ItemGoldenLasso.itemInteractionForEntity`（meta 1 = 诅咒套索）：
 * - 目标必须是敌对生物（`Monster` / `Enemy`），且存活；
 * - 生存 / 冒险模式下：排除 Boss（末影龙、凋灵），拒绝已被诅咒套索释放过的生物，
 *   且目标当前血量必须 ≤ `clamp(最大生命 / 4, 4, 10)`（见 [CursedLassoConfig.captureThreshold]）；
 * - 创造模式跳过 Boss / 已释放 / 血量检查。
 */
class CursedLassoItem(stack: ItemStack) : RebarItem(stack), InteractRebarItemHandler, EntityInteractRebarItemHandler {

    override fun getPlaceholders(): List<RebarArgument> {
        val typeId = entityTypeId(stack)
        val mob: Component = if (typeId != null) entityName(typeId) else Component.empty()
        val name: Component = displayName(stack)?.let { Component.text(it) } ?: Component.empty()
        return listOf(
            RebarArgument.of("mob", mob),
            RebarArgument.of("name", name),
        )
    }

    // ---- 捕捉：主手右键实体 ----

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteractWithEntity(event: PlayerInteractAtEntityEvent, priority: EventPriority) {
        if (event.hand != EquipmentSlot.HAND) return
        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        // 已经装有生物 / 灵魂的套索：不得覆盖；同时拦截这次右键，避免原版拴绳（材质同为 LEAD）把生物拴住。
        if (hasEntity(stack)) {
            event.isCancelled = true
            player.sendActionBar(message(player, "already_filled"))
            return
        }

        val entity = event.rightClicked
        val typeId = entity.type.key.toString()
        val mobArg = RebarArgument.of("mob", entityName(typeId))

        // 只能捕捉敌对生物：被动动物、村民、玩家、盔甲架、鱿鱼等一律拒绝。
        if (!isHostile(entity)) {
            event.isCancelled = true
            player.sendActionBar(message(player, "not_hostile", mobArg))
            return
        }
        // 死亡动画中的实体（health 已为 0）不能再捕捉。
        if (entity !is LivingEntity || entity.isDead || !entity.isValid) {
            event.isCancelled = true
            player.sendActionBar(message(player, "failed"))
            return
        }

        // 创造模式跳过 Boss / 已释放 / 血量检查（与原版一致）。
        if (player.gameMode != GameMode.CREATIVE) {
            if (entity is Boss) {
                event.isCancelled = true
                player.sendActionBar(message(player, "too_powerful", mobArg))
                return
            }
            if (isReleased(entity)) {
                event.isCancelled = true
                player.sendActionBar(message(player, "already_released", mobArg))
                return
            }
            val health = entity.health
            val maxHealth = entity.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
            val threshold = CursedLassoConfig.captureThreshold(maxHealth)
            if (health > threshold) {
                event.isCancelled = true
                player.sendActionBar(
                    message(
                        player,
                        "health_too_high",
                        mobArg,
                        RebarArgument.of("health", floor(health / 2.0).toInt()),
                        RebarArgument.of("threshold", floor(threshold / 2.0).toInt()),
                    )
                )
                return
            }
        }

        // 拍快照：失败（返回 null 或抛异常）时提示失败，不移除生物。
        val snapshot = try {
            entity.createSnapshot()
        } catch (e: Exception) {
            logWarning("捕捉 ${entity.type.key} 时创建实体快照失败", e)
            null
        }
        val nbt = try {
            snapshot?.getAsString()
        } catch (e: Exception) {
            logWarning("捕捉 ${entity.type.key} 时序列化实体快照失败", e)
            null
        }
        if (nbt.isNullOrEmpty()) {
            player.sendActionBar(message(player, "failed"))
            return
        }

        event.isCancelled = true

        // 只把自定义名字的纯文本存进套索；名字的样式不保留。
        val nameText = entity.customName()
            ?.let { PlainTextComponentSerializer.plainText().serialize(it) }
            ?.takeIf { it.isNotBlank() }

        writeCaptured(stack, nbt, typeId, nameText, soul = false)
        // stack 是主手物品的镜像，写回一次保证客户端同步；之后才移除生物，避免中途失败丢生物。
        player.inventory.setItem(EquipmentSlot.HAND, stack)

        val effectLocation = entity.location.clone().add(0.0, entity.height / 2.0, 0.0)
        entity.remove()

        val world = player.world
        world.spawnParticle(Particle.SMOKE, effectLocation, 12, 0.25, 0.35, 0.25, 0.02)
        world.spawnParticle(Particle.CRIT, effectLocation, 8, 0.2, 0.3, 0.2, 0.1)
        world.playSound(effectLocation, Sound.ITEM_LEAD_TIED, SoundCategory.PLAYERS, 1.0f, 0.6f)
        player.swingHand(EquipmentSlot.HAND)
        player.sendActionBar(message(player, "captured", mobArg))
    }

    // ---- 释放：主手右键方块 ----

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        // 仅主手右键方块；右键空气（clickedBlock == null）不释放。
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        val clicked = event.clickedBlock ?: return
        if (!hasEntity(stack)) {
            // 空套索：拦住原版拴绳（材质同为 LEAD）在栅栏上打结，避免把套索消耗掉。
            if (Tag.FENCES.isTagged(clicked.type) || Tag.FENCE_GATES.isTagged(clicked.type)) {
                event.setUseItemInHand(Event.Result.DENY)
            }
            return
        }
        if (event.useItemInHand() == Event.Result.DENY) return

        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        // 注意：PlayerInteractEvent 的 isCancelled() 等价于 useInteractedBlock() == DENY，
        // 右键空气时默认就是 DENY，不能拿 isCancelled() 做判断；这里显式禁止方块与物品使用。
        event.setUseItemInHand(Event.Result.DENY)
        event.setUseInteractedBlock(Event.Result.DENY)

        // 和平难度下禁止释放（与原版一致：检查位于最前，灵魂释放同样被拦下）。
        if (player.world.difficulty == Difficulty.PEACEFUL) {
            player.sendActionBar(message(player, "peaceful"))
            return
        }

        val typeId = entityTypeId(stack)
        val mobArg = RebarArgument.of("mob", entityName(typeId))

        // 灵魂状态（击杀吸收）：普通右键不能放出生物，只能潜行 + 右键任意方块「释放灵魂」。
        if (isSoul(stack)) {
            if (!player.isSneaking) {
                player.sendActionBar(message(player, "soul_cannot_place", mobArg))
                return
            }
            clearHeldLasso(player)
            val world = clicked.world
            val effect = clicked.location.clone().add(0.5, 0.8, 0.5)
            world.spawnParticle(Particle.SOUL, effect, 16, 0.3, 0.35, 0.3, 0.02)
            world.playSound(effect, Sound.PARTICLE_SOUL_ESCAPE, SoundCategory.PLAYERS, 1.0f, 1.0f)
            player.swingHand(EquipmentSlot.HAND)
            player.sendActionBar(message(player, "soul_released", mobArg))
            return
        }

        // 先在点击面外侧找一块能容纳生物的位置；找不到就提示失败并保留套索内容。
        val location = GoldenLassoItem.findReleaseLocation(clicked, event.blockFace)
        if (location == null) {
            player.sendActionBar(message(player, "no_space"))
            return
        }

        val nbt = stack.persistentDataContainer.get(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING)
        val entity: Entity? = if (nbt.isNullOrEmpty()) null else GoldenLassoItem.restoreEntity(nbt, location)
        if (entity == null) {
            player.sendActionBar(message(player, "release_failed"))
            return
        }

        // 名字以套索为准：铁砧改名写入的 CUSTOM_NAME 优先，其次 PDC 中的 LASSO_NAME。
        displayName(stack)?.let { name ->
            entity.customName(Component.text(name))
            entity.isCustomNameVisible = false
        }

        // 标记「已被诅咒套索释放过」：之后不能再被诅咒套索捕捉（持久化在实体 PDC 中，重载后仍保留）。
        markReleased(entity)

        // 清理套索：创造模式返还一枚全新的空套索（原版 ExU 行为），其余模式主手就地变回空套索。
        clearHeldLasso(player)

        val world = location.world
        world.spawnParticle(Particle.POOF, location.clone().add(0.0, 0.6, 0.0), 8, 0.3, 0.4, 0.3, 0.01)
        world.spawnParticle(Particle.SMOKE, location.clone().add(0.0, 0.8, 0.0), 10, 0.3, 0.4, 0.3, 0.02)
        world.playSound(location, Sound.ITEM_LEAD_UNTIED, SoundCategory.PLAYERS, 1.0f, 0.7f)
        player.swingHand(EquipmentSlot.HAND)
        player.sendActionBar(message(player, "released", mobArg))
    }

    /** 清空主手的诅咒套索：创造模式换成一枚全新的空套索，其余模式就地清空并写回。 */
    private fun clearHeldLasso(player: Player) {
        if (player.gameMode == GameMode.CREATIVE) {
            player.inventory.setItem(EquipmentSlot.HAND, emptyLasso())
        } else {
            clearLasso(stack)
            player.inventory.setItem(EquipmentSlot.HAND, stack)
        }
    }

    companion object {

        /** 物品静态 lore（模板默认行）。必须与 `ItemStackBuilder.rebar` 生成的组件一致，空套索才能与模板完全相等。 */
        private const val LORE_KEY = "verymanyutilities.item.cursed_lasso.lore"

        /** 装有生物 / 灵魂时追加的 lore 行：`<arrow> 装有：%mob%`。 */
        private const val CONTAINS_KEY = "verymanyutilities.message.cursed_lasso.contains"

        /** 灵魂状态追加的 lore 行：`<arrow> 内含灵魂（无法放出）`。 */
        private const val SOUL_LORE_KEY = "verymanyutilities.message.cursed_lasso.soul_lore"

        /** 已命名时追加的 lore 行：`<arrow> 名字：%name%`。 */
        private const val NAME_LINE_KEY = "verymanyutilities.message.cursed_lasso.named"

        private const val MESSAGE_PREFIX = "verymanyutilities.message.cursed_lasso."

        /** `LASSO_NAMED` / `CURSED_LASSO_RELEASED` / `CURSED_LASSO_SOUL` 的「是」取值（统一为 BYTE）。 */
        private const val FLAG_SET: Byte = 1
        private const val FLAG_UNSET: Byte = 0

        /**
         * 物品注册模板。LEAD 默认堆叠 64，这里必须设为 1（一枚套索只装一只生物）。
         */
        fun newLasso(): ItemStack =
            ItemStackBuilder.rebar(Material.LEAD, VmuKeys.CURSED_LASSO)
                .set(DataComponentTypes.MAX_STACK_SIZE, 1)
                .build()

        /** 一枚全新的空诅咒套索（取 Rebar 注册模板）。 */
        fun emptyLasso(): ItemStack =
            RebarRegistry.ITEMS[VmuKeys.CURSED_LASSO]?.createNewItemStack() ?: newLasso()

        fun isCursedLasso(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.CURSED_LASSO)

        /** 套索中是否装有生物或灵魂。 */
        fun hasEntity(stack: ItemStack): Boolean {
            val nbt = stack.persistentDataContainer.get(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING)
            return !nbt.isNullOrEmpty()
        }

        /** 是否为「击杀吸收的灵魂」状态（只能潜行 + 右键方块释放，不能放出生物）。 */
        fun isSoul(stack: ItemStack): Boolean =
            stack.persistentDataContainer.get(VmuKeys.CURSED_LASSO_SOUL, PersistentDataType.BYTE)?.toInt() == 1

        /** 被捕捉生物的实体类型 ID（如 `minecraft:zombie`）。 */
        fun entityTypeId(stack: ItemStack): String? = GoldenLassoItem.entityTypeId(stack)

        /** 释放 / 展示时使用的名字：CUSTOM_NAME 优先，其次 LASSO_NAME。 */
        fun displayName(stack: ItemStack): String? = GoldenLassoItem.displayName(stack)

        fun isNamed(stack: ItemStack): Boolean = GoldenLassoItem.isNamed(stack)

        /** 实体类型 ID → 客户端可翻译的名称组件（`entity.minecraft.zombie` 之类）。 */
        fun entityName(typeId: String?): Component = GoldenLassoItem.entityName(typeId)

        /**
         * 敌对生物判定（对应原版 `IMob`）：`Monster`（僵尸、骷髅、苦力怕、蜘蛛、女巫、史莱姆、恶魂……）
         * 或 `Enemy`（含 Boss：末影龙、凋灵、监守者等）。玩家、盔甲架、被动动物、村民均不属于此类。
         */
        fun isHostile(entity: Entity): Boolean =
            entity !is Player && entity !is ArmorStand && (entity is Monster || entity is Enemy)

        /** 实体是否已被诅咒套索释放过（`CURSED_LASSO_RELEASED == 1`）。 */
        fun isReleased(entity: Entity): Boolean =
            entity.persistentDataContainer.get(VmuKeys.CURSED_LASSO_RELEASED, PersistentDataType.BYTE)?.toInt() == 1

        /** 给实体写入「已被诅咒套索释放」标记（`CURSED_LASSO_RELEASED = 1`，持久化在实体 PDC 中）。 */
        fun markReleased(entity: Entity) {
            entity.persistentDataContainer.set(VmuKeys.CURSED_LASSO_RELEASED, PersistentDataType.BYTE, FLAG_SET)
        }

        /** 渲染 `message.cursed_lasso.*` 消息（服务端按玩家语言翻译，占位符由 [RebarArgument] 替换）。 */
        fun message(player: Player, key: String, vararg args: RebarArgument): Component =
            GlobalTranslator.render(
                Component.translatable(MESSAGE_PREFIX + key, *args),
                player.locale(),
            )

        /**
         * 按套索当前状态（从 `stack` 的 PDC / 组件读取）重建 LORE：
         * - 第 1 行：`item.cursed_lasso.lore` 静态提示（与模板一致，传空 fallback）；
         * - 装有内容时追加：空行、`message.cursed_lasso.contains`（含 `%mob%`）；
         * - 灵魂状态再追加：`message.cursed_lasso.soul_lore`；
         * - 已命名时再追加：`message.cursed_lasso.named`（含 `%name%`）。
         */
        fun rebuildLore(stack: ItemStack) {
            val lines = mutableListOf<ComponentLike>()
            lines.add(Component.translatable(LORE_KEY, ""))
            if (hasEntity(stack)) {
                lines.add(Component.empty())
                lines.add(Component.translatable(CONTAINS_KEY))
                if (isSoul(stack)) lines.add(Component.translatable(SOUL_LORE_KEY))
                if (isNamed(stack)) lines.add(Component.translatable(NAME_LINE_KEY))
            }
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines))
        }

        /**
         * 写入捕捉 / 灵魂结果：快照、实体类型、名字（可为空）、灵魂标记、附魔光效与 lore。
         *
         * [soul] 为 true 时写入 `CURSED_LASSO_SOUL=1`（击杀吸收的灵魂），否则清除该标记（直接捕捉的生物）。
         */
        fun writeCaptured(stack: ItemStack, snapshot: String, typeId: String, name: String?, soul: Boolean = false) {
            stack.editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING, snapshot)
                pdc.set(VmuKeys.LASSO_ENTITY_TYPE, PersistentDataType.STRING, typeId)
                if (soul) {
                    pdc.set(VmuKeys.CURSED_LASSO_SOUL, PersistentDataType.BYTE, FLAG_SET)
                } else {
                    pdc.remove(VmuKeys.CURSED_LASSO_SOUL)
                }
                if (name != null) {
                    pdc.set(VmuKeys.LASSO_NAME, PersistentDataType.STRING, name)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, FLAG_SET)
                } else {
                    pdc.remove(VmuKeys.LASSO_NAME)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, FLAG_UNSET)
                }
            }
            if (name != null) {
                stack.setData(DataComponentTypes.CUSTOM_NAME, Component.text(name))
            } else {
                stack.resetData(DataComponentTypes.CUSTOM_NAME)
            }
            // 与空套索区分：附魔光效（不写入 ENCHANTMENTS，不会触发原版附魔逻辑）。
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            rebuildLore(stack)
        }

        /** 把套索还原为空白状态（释放 / 释放灵魂后主手留在原位的物品）。 */
        fun clearLasso(stack: ItemStack) {
            stack.editPersistentDataContainer { pdc ->
                pdc.remove(VmuKeys.LASSO_ENTITY)
                pdc.remove(VmuKeys.LASSO_ENTITY_TYPE)
                pdc.remove(VmuKeys.LASSO_NAME)
                pdc.remove(VmuKeys.LASSO_NAMED)
                pdc.remove(VmuKeys.CURSED_LASSO_SOUL)
            }
            stack.resetData(DataComponentTypes.CUSTOM_NAME)
            stack.resetData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(listOf<ComponentLike>(Component.translatable(LORE_KEY, ""))))
        }

        private fun logWarning(message: String, e: Exception? = null) {
            val logger = VeryManyUtilitiesAddon.instance.logger
            if (e != null) logger.log(Level.WARNING, "[CursedLasso] $message", e) else logger.warning("[CursedLasso] $message")
        }
    }
}

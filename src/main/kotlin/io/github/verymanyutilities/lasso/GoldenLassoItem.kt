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
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.AbstractVillager
import org.bukkit.entity.Animals
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Bat
import org.bukkit.entity.Enemy
import org.bukkit.entity.Entity
import org.bukkit.entity.GlowSquid
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Monster
import org.bukkit.entity.Player
import org.bukkit.entity.Squid
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.util.BoundingBox
import java.util.logging.Level

/**
 * 黄金套索（Golden Lasso，ExU 复古）。
 *
 * 同一枚物品 key 承载两种状态（全部存于 PDC）：
 * - 空套索：只有 `item.golden_lasso.lore` 的静态提示；
 * - 装有生物的套索：`LASSO_ENTITY` 保存 `EntitySnapshot.getAsString()` 的 NBT 字符串，
 *   `LASSO_ENTITY_TYPE` 保存实体类型 ID（存档 / lore 展示用），`LASSO_NAME` / `LASSO_NAMED` 保存名字。
 *
 * 交互：
 * - 主手右键实体：被动动物 / 村民 → 拍快照塞进套索并移除实体；
 * - 主手右键方块：在点击面外侧还原生物并把套索清空（创造模式返还一枚新的空套索）。
 *
 * 铁砧改名与合成台随机命名见 [GoldenLassoListener]；物品、配方注册见 [GoldenLasso]。
 */
class GoldenLassoItem(stack: ItemStack) : RebarItem(stack), InteractRebarItemHandler, EntityInteractRebarItemHandler {

    /**
     * 提供给 `item.golden_lasso.*` / `message.golden_lasso.*` 中 `%mob%`、`%name%` 占位符的值。
     *
     * `%mob%` 是实体类型的翻译组件（`entity.minecraft.cow` 等），由客户端按自己的语言渲染，
     * 中文 / 英文客户端都能显示正确的生物名。每次物品同步给玩家时 Rebar 都会重新调用本方法，
     * 因此铁砧改名（CUSTOM_NAME 变化）后 lore 里的名字也会跟着变。
     */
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

        // 已经装有生物的套索：不得覆盖；同时拦截这次右键，避免原版拴绳（材质同为 LEAD）把生物拴住。
        if (hasEntity(stack)) {
            event.isCancelled = true
            player.sendActionBar(message(player, "already_filled"))
            return
        }

        // 只能捕捉被动动物与村民类；其它目标同样拦截原版交互并给出提示。
        val entity = event.rightClicked
        if (!isCapturable(entity)) {
            event.isCancelled = true
            player.sendActionBar(message(player, "not_passive"))
            return
        }

        // 拍快照：失败（返回 null 或抛异常）时提示失败，不取消事件、不移除生物。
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

        val typeId = entity.type.key.toString()
        // 只把自定义名字的纯文本存进套索；名字的样式不保留（与原版套索一致）。
        val nameText = entity.customName()
            ?.let { PlainTextComponentSerializer.plainText().serialize(it) }
            ?.takeIf { it.isNotBlank() }

        writeCaptured(stack, nbt, typeId, nameText)
        // stack 是主手物品的镜像，写回一次保证客户端同步；之后才移除生物，避免中途失败丢生物。
        player.inventory.setItem(EquipmentSlot.HAND, stack)

        // 粒子中心取生物碰撞箱中部；在移除前记下位置与高度。
        val effectLocation = entity.location.clone().add(0.0, entity.height / 2.0, 0.0)
        entity.remove()

        val world = player.world
        world.spawnParticle(Particle.POOF, effectLocation, 8, 0.25, 0.35, 0.25, 0.01)
        world.playSound(effectLocation, Sound.ITEM_LEAD_TIED, SoundCategory.PLAYERS, 1.0f, 1.0f)
        player.swingHand(EquipmentSlot.HAND)
        player.sendActionBar(message(player, "captured", RebarArgument.of("mob", entityName(typeId))))
    }

    // ---- 释放：主手右键方块 ----

    @MultiHandler(priorities = [EventPriority.NORMAL])
    override fun onInteract(event: PlayerInteractEvent, priority: EventPriority) {
        // 仅主手右键方块；右键空气（clickedBlock == null）不释放。
        if (event.hand != EquipmentSlot.HAND || !event.action.isRightClick) return
        val clicked = event.clickedBlock ?: return
        if (!hasEntity(stack)) return
        if (event.useItemInHand() == Event.Result.DENY) return

        val player = event.player
        if (player.gameMode == GameMode.SPECTATOR) return

        // 注意：PlayerInteractEvent 的 isCancelled() 等价于 useInteractedBlock() == DENY，
        // 右键空气时默认就是 DENY，不能拿 isCancelled() 做判断；这里显式禁止方块与物品使用。
        event.setUseItemInHand(Event.Result.DENY)
        event.setUseInteractedBlock(Event.Result.DENY)

        val typeId = entityTypeId(stack)

        // 先在点击面外侧找一块能容纳生物的位置；找不到就提示失败并保留套索内容。
        val location = findReleaseLocation(clicked, event.blockFace)
        if (location == null) {
            player.sendActionBar(message(player, "no_space"))
            return
        }

        val nbt = stack.persistentDataContainer.get(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING)
        val entity: Entity? = if (nbt.isNullOrEmpty()) null else restoreEntity(nbt, location)
        if (entity == null) {
            player.sendActionBar(message(player, "release_failed"))
            return
        }

        // 名字以套索为准：铁砧改名 / 合成台随机命名写入的 CUSTOM_NAME 优先，其次 PDC 中的 LASSO_NAME。
        displayName(stack)?.let { name ->
            entity.customName(Component.text(name))
            entity.isCustomNameVisible = false
        }

        // 清理套索：创造模式返还一枚全新的空套索（原版 ExU 行为），其余模式主手就地变回空套索。
        if (player.gameMode == GameMode.CREATIVE) {
            player.inventory.setItem(EquipmentSlot.HAND, emptyLasso())
        } else {
            clearLasso(stack)
            player.inventory.setItem(EquipmentSlot.HAND, stack)
        }

        val world = location.world
        world.spawnParticle(Particle.POOF, location.clone().add(0.0, 0.6, 0.0), 8, 0.3, 0.4, 0.3, 0.01)
        world.playSound(location, Sound.ITEM_LEAD_UNTIED, SoundCategory.PLAYERS, 1.0f, 1.0f)
        player.swingHand(EquipmentSlot.HAND)
        player.sendActionBar(message(player, "released", RebarArgument.of("mob", entityName(typeId))))
    }

    companion object {

        /** 物品静态 lore（模板默认行）。必须与 `ItemStackBuilder.rebar` 生成的组件一致，空套索才能与模板完全相等。 */
        private const val LORE_KEY = "verymanyutilities.item.golden_lasso.lore"

        /** 装有生物时追加的 lore 行：`<arrow> 装有：%mob%`。 */
        private const val CONTAINS_KEY = "verymanyutilities.message.golden_lasso.contains"

        /** 已命名时追加的 lore 行：`<arrow> 名字：%name%`。 */
        private const val NAME_LINE_KEY = "verymanyutilities.message.golden_lasso.named"

        private const val MESSAGE_PREFIX = "verymanyutilities.message.golden_lasso."

        /** `LASSO_NAMED` 的取值：1 已命名 / 0 未命名。 */
        private val NAMED: Byte = 1
        private val UNNAMED: Byte = 0

        /** 释放位置候选（相对点击面外侧那格的偏移），按优先级从近到远尝试。 */
        private val SPAWN_OFFSETS = listOf(
            Triple(0, 0, 0),
            Triple(0, 1, 0),
            Triple(0, 2, 0),
            Triple(1, 0, 0), Triple(-1, 0, 0), Triple(0, 0, 1), Triple(0, 0, -1),
            Triple(1, 1, 0), Triple(-1, 1, 0), Triple(0, 1, 1), Triple(0, 1, -1),
        )

        /**
         * 物品注册模板。LEAD 默认堆叠 64，这里必须设为 1（一枚套索只装一只生物）。
         */
        fun newLasso(): ItemStack =
            ItemStackBuilder.rebar(Material.LEAD, VmuKeys.GOLDEN_LASSO)
                .set(DataComponentTypes.MAX_STACK_SIZE, 1)
                .build()

        /** 一枚全新的空套索（取 Rebar 注册模板，保证与创造模式物品栏 / 指南里的完全一致）。 */
        fun emptyLasso(): ItemStack =
            RebarRegistry.ITEMS[VmuKeys.GOLDEN_LASSO]?.createNewItemStack() ?: newLasso()

        fun isLasso(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.GOLDEN_LASSO)

        /** 套索中是否装有生物。 */
        fun hasEntity(stack: ItemStack): Boolean {
            val nbt = stack.persistentDataContainer.get(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING)
            return !nbt.isNullOrEmpty()
        }

        /** 被捕捉生物的实体类型 ID（如 `minecraft:cow`）。 */
        fun entityTypeId(stack: ItemStack): String? =
            stack.persistentDataContainer.get(VmuKeys.LASSO_ENTITY_TYPE, PersistentDataType.STRING)
                ?.takeIf { it.isNotBlank() }

        /** `CUSTOM_NAME` 组件（铁砧改名 / 随机命名 / 带名字被捕）的纯文本；为空时返回 null。 */
        fun customNameText(stack: ItemStack): String? {
            val custom = stack.getData(DataComponentTypes.CUSTOM_NAME) ?: return null
            val text = PlainTextComponentSerializer.plainText().serialize(custom)
            return text.takeIf { it.isNotBlank() }
        }

        /** PDC 中保存的名字（`LASSO_NAME`）。 */
        fun lassoName(stack: ItemStack): String? =
            stack.persistentDataContainer.get(VmuKeys.LASSO_NAME, PersistentDataType.STRING)
                ?.takeIf { it.isNotBlank() }

        /** 释放 / 展示时使用的名字：CUSTOM_NAME 优先，其次 LASSO_NAME。 */
        fun displayName(stack: ItemStack): String? = customNameText(stack) ?: lassoName(stack)

        /**
         * 是否「已命名」：`LASSO_NAMED == 1`，或带有非空的 `CUSTOM_NAME`。
         *
         * 已命名的套索不能再通过合成台随机改名（铁砧仍可改名，见 [GoldenLassoListener]）。
         */
        fun isNamed(stack: ItemStack): Boolean {
            val pdc = stack.persistentDataContainer
            // 写入统一用 BYTE。Paper 的 PDC 不支持按错误类型探测（会抛异常），这里只读 BYTE。
            pdc.get(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE)?.let { if (it.toInt() == 1) return true }
            return customNameText(stack) != null
        }

        /** 实体类型 ID → 客户端可翻译的名称组件（`entity.minecraft.cow` 之类，中英文客户端各自正确显示）。 */
        fun entityName(typeId: String?): Component {
            if (typeId.isNullOrBlank()) return Component.empty()
            val key = NamespacedKey.fromString(typeId) ?: return Component.text(typeId)
            val type = Registry.ENTITY_TYPE.get(key) ?: return Component.text(typeId)
            return Component.translatable(type.translationKey())
        }

        /** 渲染 `message.golden_lasso.*` 消息（服务端按玩家语言翻译，占位符由 [RebarArgument] 替换）。 */
        fun message(player: Player, key: String, vararg args: RebarArgument): Component =
            GlobalTranslator.render(
                Component.translatable(MESSAGE_PREFIX + key, *args),
                player.locale(),
            )

        /**
         * 按套索当前状态（从 `stack` 的 PDC / 组件读取）重建 LORE：
         * - 第 1 行：`item.golden_lasso.lore` 静态提示（与模板一致，传空 fallback）；
         * - 装有生物时追加：空行、`message.golden_lasso.contains`（含 `%mob%`）；
         * - 已命名时再追加：`message.golden_lasso.named`（含 `%name%`）。
         *
         * 动态行只写「翻译组件 + 占位符」，具体文本由 Rebar 在物品同步给玩家时按玩家语言渲染，
         * 因此不依赖客户端认识本插件的 key，也不需要在代码里写死任何语言的文本。
         */
        fun rebuildLore(stack: ItemStack) {
            val lines = mutableListOf<ComponentLike>()
            lines.add(staticLoreLine())
            if (hasEntity(stack)) {
                lines.add(Component.empty())
                lines.add(Component.translatable(CONTAINS_KEY))
                if (isNamed(stack)) lines.add(Component.translatable(NAME_LINE_KEY))
            }
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines))
        }

        /** 模板里 `item.golden_lasso.lore` 对应的组件（空 fallback 与 `ItemStackBuilder.defaultTranslatableLore` 相同）。 */
        private fun staticLoreLine(): Component = Component.translatable(LORE_KEY, "")

        /** 写入捕捉结果：快照、实体类型、名字（可为空）、发光与 lore。 */
        fun writeCaptured(stack: ItemStack, snapshot: String, typeId: String, name: String?) {
            stack.editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.LASSO_ENTITY, PersistentDataType.STRING, snapshot)
                pdc.set(VmuKeys.LASSO_ENTITY_TYPE, PersistentDataType.STRING, typeId)
                if (name != null) {
                    pdc.set(VmuKeys.LASSO_NAME, PersistentDataType.STRING, name)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, NAMED)
                } else {
                    pdc.remove(VmuKeys.LASSO_NAME)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, UNNAMED)
                }
            }
            if (name != null) {
                stack.setData(DataComponentTypes.CUSTOM_NAME, Component.text(name))
            } else {
                // 未命名的生物：清掉套索上可能残留的自定义名（例如把空套索在铁砧里改过名）。
                stack.resetData(DataComponentTypes.CUSTOM_NAME)
            }
            // 与空套索区分：附魔光效（不写入 ENCHANTMENTS，不会触发原版附魔逻辑）。
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            rebuildLore(stack)
        }

        /** 合成台随机命名：随机名同时写入 `LASSO_NAME`（`LASSO_NAMED=1`）与 `CUSTOM_NAME`，并重建 lore。 */
        fun applyRandomName(stack: ItemStack, name: String) {
            stack.editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.LASSO_NAME, PersistentDataType.STRING, name)
                pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, NAMED)
            }
            stack.setData(DataComponentTypes.CUSTOM_NAME, Component.text(name))
            rebuildLore(stack)
        }

        /**
         * 铁砧改名结果同步：把新名字写进 `LASSO_NAME` 并标记已命名；[name] 为 null 表示玩家清空了名字，
         * 此时移除 `LASSO_NAME` 并把 `LASSO_NAMED` 归零（可以重新在合成台随机命名）。
         *
         * 不修改 `CUSTOM_NAME`（原版铁砧已经写好），只额外更新 PDC 与 lore。
         */
        fun applyAnvilName(stack: ItemStack, name: String?) {
            stack.editPersistentDataContainer { pdc ->
                if (name != null) {
                    pdc.set(VmuKeys.LASSO_NAME, PersistentDataType.STRING, name)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, NAMED)
                } else {
                    pdc.remove(VmuKeys.LASSO_NAME)
                    pdc.set(VmuKeys.LASSO_NAMED, PersistentDataType.BYTE, UNNAMED)
                }
            }
            rebuildLore(stack)
        }

        /** 把套索还原为空白状态（生存 / 冒险模式释放后主手留在原位的物品）。 */
        fun clearLasso(stack: ItemStack) {
            stack.editPersistentDataContainer { pdc ->
                pdc.remove(VmuKeys.LASSO_ENTITY)
                pdc.remove(VmuKeys.LASSO_ENTITY_TYPE)
                pdc.remove(VmuKeys.LASSO_NAME)
                pdc.remove(VmuKeys.LASSO_NAMED)
            }
            stack.resetData(DataComponentTypes.CUSTOM_NAME)
            stack.resetData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(listOf<ComponentLike>(staticLoreLine())))
        }

        /**
         * 可捕捉判定：被动动物（牛、羊、猪、鸡、马、狼、猫、兔、羊驼、蜜蜂、美西螈、熊猫等，
         * 即 `org.bukkit.entity.Animals`）与村民类（村民、流浪商人，即 `AbstractVillager`）。
         *
         * 显式排除：
         * - 玩家、盔甲架；
         * - 敌对生物（`Monster` / `Enemy`）；
         * - 鱿鱼、发光鱿鱼、蝙蝠（它们本来就不是 `Animals`，这里写明意图，避免日后放宽判定时误捕）。
         */
        fun isCapturable(entity: Entity): Boolean {
            if (entity is Player || entity is ArmorStand) return false
            if (entity is Monster || entity is Enemy) return false
            if (entity is Squid || entity is GlowSquid || entity is Bat) return false
            return entity is Animals || entity is AbstractVillager
        }

        /**
         * 在点击方块被点击的那一面外侧找一块能容纳生物的位置：可通行（本体与上方一格都不能被方块挡住）、
         * 世界边界内、区块已加载，且不与现有实体的碰撞箱重叠。主位置不行时按 [SPAWN_OFFSETS] 向上 / 四周找。
         */
        internal fun findReleaseLocation(clicked: Block, face: BlockFace): Location? {
            val base = clicked.getRelative(face)
            val world = base.world
            for ((dx, dy, dz) in SPAWN_OFFSETS) {
                val block = base.getRelative(dx, dy, dz)
                // 生物至少占 y 与 y+1 两格，必须都在世界高度内。
                if (block.y < world.minHeight || block.y + 1 >= world.maxHeight) continue
                if (!world.isChunkLoaded(block.x shr 4, block.z shr 4)) continue
                if (!block.isPassable || !block.getRelative(BlockFace.UP).isPassable) continue
                val location = Location(world, block.x + 0.5, block.y.toDouble(), block.z + 0.5)
                if (!world.worldBorder.isInside(location)) continue
                if (overlapsEntity(location)) continue
                return location
            }
            return null
        }

        /** 预估生物碰撞箱（宽 0.8、高 1.9，已覆盖绝大多数可捕捉生物）是否与周围存活实体重叠。 */
        internal fun overlapsEntity(feet: Location): Boolean {
            val box = BoundingBox(
                feet.x - 0.4, feet.y, feet.z - 0.4,
                feet.x + 0.4, feet.y + 1.9, feet.z + 0.4,
            )
            return feet.world.getNearbyEntities(feet, 1.2, 1.2, 1.2).any { entity ->
                if (entity.isDead || entity !is LivingEntity) return@any false
                if (entity is Player && entity.gameMode == GameMode.SPECTATOR) return@any false
                entity.boundingBox.overlaps(box)
            }
        }

        /** 快照顶层的 UUID 字段（SNBT 形式 `UUID:[I;1,2,3,4]`）。 */
        private val UUID_WITH_LEADING_COMMA = Regex(",UUID:\\[I;[^\\]]*](?=[,}])")
        private val UUID_BEFORE_COMMA = Regex("\\{UUID:\\[I;[^\\]]*](,)")

        /**
         * 去掉快照顶层的 `UUID`：让每次释放都像刷怪蛋一样生成新的实体 UUID。
         *
         * 否则创造模式复制（中键选取 / Ctrl+中键）出来的多枚套索携带同一个 UUID，
         * 第一只释放成功后其余的会因 UUID 冲突无法加入世界。匹配不到时原样返回，不影响正常流程。
         */
        internal fun stripUuid(snbt: String): String =
            snbt.replace(UUID_WITH_LEADING_COMMA, "").replace(UUID_BEFORE_COMMA, "{")

        /**
         * 用 Paper 的 `EntityFactory` / `EntitySnapshot` 还原生物并生成到 [location]。
         * 先尝试去掉 UUID 的快照，解析或生成失败时再退回原始快照；全部失败返回 null（调用方保留套索内容）。
         */
        internal fun restoreEntity(nbt: String, location: Location): Entity? {
            val factory = Bukkit.getEntityFactory()
            for (candidate in listOf(stripUuid(nbt), nbt).distinct()) {
                try {
                    val snapshot = factory.createEntitySnapshot(candidate)
                    val entity: Entity? = snapshot.createEntity(location)
                    if (entity != null) return entity
                } catch (e: Exception) {
                    logWarning("释放生物失败（${location.world.name} ${location.blockX},${location.blockY},${location.blockZ}）", e)
                }
            }
            return null
        }

        private fun logWarning(message: String, e: Exception? = null) {
            val logger = VeryManyUtilitiesAddon.instance.logger
            if (e != null) logger.log(Level.WARNING, "[GoldenLasso] $message", e) else logger.warning("[GoldenLasso] $message")
        }
    }
}

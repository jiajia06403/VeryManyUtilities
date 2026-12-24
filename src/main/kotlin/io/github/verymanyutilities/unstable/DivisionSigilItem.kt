package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.interfaces.InventoryTickerRebarItem
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.NamespacedKey
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import kotlin.math.abs

/**
 * 分割徽章（Division Sigil，ExU 复古）。
 *
 * 三种状态共用同一个 Rebar 物品 key，状态存于 PDC：
 * - [STATE_INACTIVE]：地牢 / 凋灵掉落，需午夜祭坛献祭激活；
 * - [STATE_ACTIVE]：可使用 [UnstableConfig.UnstableSettings.sigilUses] 次，用于制作不稳定金属；
 * - [STATE_PSEUDO]：伪逆徽章，无限耐久，用于制作莫比乌斯"稳定/不稳定"锭。
 *
 * 午夜时未激活徽章会发光（与 ExU 一致，用来判断巫异时刻是否到来）。
 */
class DivisionSigilItem(stack: ItemStack) : RebarItem(stack), InventoryTickerRebarItem {

    override val baseTickInterval: Long = 20L

    val state: Int get() = stateOf(stack)
    val uses: Int get() = usesOf(stack)

    override fun getPlaceholders(): List<RebarArgument> {
        // 未激活徽章不显示耐久（使用次数）后缀。
        val usesText: Component = when (state) {
            STATE_INACTIVE -> Component.empty()
            STATE_PSEUDO -> Component.translatable("verymanyutilities.message.sigil.uses_infinite")
            else -> Component.translatable(
                "verymanyutilities.message.sigil.uses_remaining",
                RebarArgument.of("uses", uses.toString()),
            )
        }
        return listOf(
            RebarArgument.of(
                "state",
                Component.translatable("verymanyutilities.message.sigil.state.${stateName(state)}"),
            ),
            RebarArgument.of("uses_text", usesText),
        )
    }

    override fun onTick(player: org.bukkit.entity.Player) {
        // 只在午夜窗口内切换发光外观，避免每 tick 改写背包导致无谓同步。
        val midnight = isMidnight(player.world.time, UnstableConfig.settings.midnightWindow)
        val shouldGlint = state != STATE_INACTIVE || midnight
        val glint = stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE) ?: false
        if (glint == shouldGlint) return

        val updated = stack.clone().apply {
            setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, shouldGlint)
        }
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            val current = inventory.getItem(slot) ?: continue
            if (isSigil(current) && current.isSimilar(stack)) {
                inventory.setItem(slot, updated)
                return
            }
        }
    }

    companion object {
        const val STATE_INACTIVE = 0
        const val STATE_ACTIVE = 1
        const val STATE_PSEUDO = 2

        val MODEL_INACTIVE: NamespacedKey = NamespacedKey.minecraft("paper")
        val MODEL_ACTIVE: NamespacedKey = NamespacedKey.minecraft("clock")
        val MODEL_PSEUDO: NamespacedKey = NamespacedKey.minecraft("end_crystal")

        private fun stateName(state: Int): String = when (state) {
            STATE_ACTIVE -> "active"
            STATE_PSEUDO -> "pseudo"
            else -> "inactive"
        }

        fun isMidnight(worldTime: Long, window: Int): Boolean {
            val time = Math.floorMod(worldTime, 24000L)
            // midnightWindow 被 clamp 在 60..6000，18000±window 不会跨过 24000，无需回绕处理。
            return abs(time - 18000L) <= window
        }

        /** 创建指定状态的徽章栈。 */
        fun stack(state: Int, uses: Int = UnstableConfig.settings.sigilUses): ItemStack {
            val settings = UnstableConfig.settings
            val template = ItemStackBuilder.rebar(org.bukkit.Material.PAPER, VmuKeys.DIVISION_SIGIL)
                .set(DataComponentTypes.ITEM_MODEL, modelOf(state))
                .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, state != STATE_INACTIVE)
                .set(DataComponentTypes.MAX_STACK_SIZE, 1)
                .build()
            return applyState(template, state, if (state == STATE_PSEUDO) Int.MAX_VALUE else uses.coerceIn(0, settings.sigilUses))
        }

        fun modelOf(state: Int): NamespacedKey = when (state) {
            STATE_ACTIVE -> MODEL_ACTIVE
            STATE_PSEUDO -> MODEL_PSEUDO
            else -> MODEL_INACTIVE
        }

        fun applyState(stack: ItemStack, state: Int, uses: Int): ItemStack = stack.apply {
            editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.SIGIL_STATE, org.bukkit.persistence.PersistentDataType.INTEGER, state)
                pdc.set(VmuKeys.SIGIL_USES, org.bukkit.persistence.PersistentDataType.INTEGER, uses)
            }
            setData(DataComponentTypes.ITEM_MODEL, modelOf(state))
            setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, state != STATE_INACTIVE)
        }

        fun stateOf(stack: ItemStack?): Int =
            stack?.persistentDataContainer?.get(VmuKeys.SIGIL_STATE, org.bukkit.persistence.PersistentDataType.INTEGER)
                ?: STATE_INACTIVE

        fun usesOf(stack: ItemStack?): Int =
            stack?.persistentDataContainer?.get(VmuKeys.SIGIL_USES, org.bukkit.persistence.PersistentDataType.INTEGER)
                ?: 0

        fun isSigil(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.DIVISION_SIGIL)

        /** 消耗一次使用次数；返回消耗后的徽章（耗尽时退回未激活状态）。 */
        fun consumeUse(stack: ItemStack): ItemStack {
            val state = stateOf(stack)
            if (state != STATE_ACTIVE) return stack
            val remaining = usesOf(stack) - 1
            return if (remaining <= 0) {
                applyState(stack.clone(), STATE_INACTIVE, 0)
            } else {
                stack.clone().apply {
                    editPersistentDataContainer { pdc ->
                        pdc.set(VmuKeys.SIGIL_USES, org.bukkit.persistence.PersistentDataType.INTEGER, remaining)
                    }
                }
            }
        }
    }
}

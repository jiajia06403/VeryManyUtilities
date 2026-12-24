package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.interfaces.UnmergeableRebarItem
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/** 会爆炸的不稳定金属锭（最大堆叠 1，带 10 秒倒计时与 fresh 标记）。 */
class UnstableIngotItem(stack: ItemStack) : RebarItem(stack), UnmergeableRebarItem

/** 半稳定金属粒（金粒路线，可堆叠 64，安全；9 粒合成稳定锭）。 */
class UnstableNuggetItem(stack: ItemStack) : RebarItem(stack)

/** 莫比乌斯"稳定/不稳定"锭（伪逆徽章路线，可堆叠 64，不爆炸）。 */
class MobiusIngotItem(stack: ItemStack) : RebarItem(stack)

/** 三种不稳定金属的统一构造与判定工具。 */
object UnstableMetals {

    fun freshIngot(): ItemStack {
        val template = ItemStackBuilder.rebar(Material.IRON_INGOT, VmuKeys.UNSTABLE_INGOT)
            .set(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("iron_ingot"))
            .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            .set(DataComponentTypes.MAX_STACK_SIZE, 1)
            .build()
        return arm(template)
    }

    fun isIngot(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.UNSTABLE_INGOT)

    fun hasExpiry(stack: ItemStack?): Boolean =
        isIngot(stack) && stack!!.persistentDataContainer.has(VmuKeys.UNSTABLE_EXPIRES_AT, PersistentDataType.LONG)

    /**
     * 为尚未计时的不稳定金属锭启动倒计时并返回新栈（已计时则原样返回）。
     *
     * 到期时刻按 Unix 毫秒记录（`now + expiryTicks * 50`），避免依赖服务器 tick 计数，
     * 重启或跨服后仍能正确判断是否到期。指南发放、容器取出、地面捡起等任何来源的
     * 金属锭都会在首次被观测到时进入倒计时。
     */
    fun arm(stack: ItemStack): ItemStack {
        if (!isIngot(stack) || hasExpiry(stack)) return stack
        return stack.clone().apply {
            editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.UNSTABLE_FRESH, PersistentDataType.BYTE, 1)
                pdc.set(
                    VmuKeys.UNSTABLE_EXPIRES_AT,
                    PersistentDataType.LONG,
                    System.currentTimeMillis() + UnstableConfig.settings.expiryTicks.toLong() * 50L,
                )
            }
        }
    }

    fun nugget(): ItemStack =
        ItemStackBuilder.rebar(Material.GOLD_NUGGET, VmuKeys.UNSTABLE_NUGGET)
            .set(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("gold_nugget"))
            .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            .build()

    fun mobiusIngot(): ItemStack =
        // 材质与注册模板一致，直接使用下界合金锭（无需额外的 ITEM_MODEL 覆盖）。
        ItemStackBuilder.rebar(Material.NETHERITE_INGOT, VmuKeys.MOBIUS_INGOT)
            .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            .build()

    fun isFreshIngot(stack: ItemStack?): Boolean =
        RebarItem.isRebarItem(stack, VmuKeys.UNSTABLE_INGOT) &&
            (stack?.persistentDataContainer?.get(VmuKeys.UNSTABLE_FRESH, PersistentDataType.BYTE) ?: 0.toByte()) != 0.toByte()

    fun expiresAt(stack: ItemStack?): Long =
        stack?.persistentDataContainer?.get(VmuKeys.UNSTABLE_EXPIRES_AT, PersistentDataType.LONG) ?: Long.MAX_VALUE
}

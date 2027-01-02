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

/**
 * 不稳定金属锭：同一物品同时承载两种形态。
 * - 稳定普通锭（注册模板 / 指南发放 / 9 粒合成）：最大堆叠 64，不带 `fresh` 与到期标记，永不爆炸；
 * - 会爆炸的不稳定金属锭（分割徽章直接切出）：最大堆叠 1，带 `fresh` 标记与 10 秒倒计时。
 */
class UnstableIngotItem(stack: ItemStack) : RebarItem(stack), UnmergeableRebarItem

/** 半稳定金属粒（金粒路线，可堆叠 64，安全；9 粒合成稳定锭）。 */
class UnstableNuggetItem(stack: ItemStack) : RebarItem(stack)

/** 莫比乌斯"稳定/不稳定"锭（伪逆徽章路线，可堆叠 64，不爆炸）。 */
class MobiusIngotItem(stack: ItemStack) : RebarItem(stack)

/** 三种不稳定金属的统一构造与判定工具。 */
object UnstableMetals {

    /**
     * 稳定普通不稳定金属锭的注册模板（指南发放、`/rebar give`、注册用）。
     *
     * 最大堆叠 64，不带 `UNSTABLE_FRESH` / `UNSTABLE_EXPIRES_AT` 标记，因此不会被
     * [UnstableExplosionManager] 计时或引爆；外观与会爆炸形态一致（铁锭模型 + 附魔光效）。
     */
    fun ingotTemplate(): ItemStack =
        ItemStackBuilder.rebar(Material.IRON_INGOT, VmuKeys.UNSTABLE_INGOT)
            .set(DataComponentTypes.ITEM_MODEL, NamespacedKey.minecraft("iron_ingot"))
            .set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
            .set(DataComponentTypes.MAX_STACK_SIZE, 64)
            .build()

    /** 稳定普通锭（9 粒合成产物等），可堆叠 64 且永不爆炸。 */
    fun stableIngot(): ItemStack = ingotTemplate().clone()

    /**
     * 会爆炸的不稳定金属锭（分割徽章直接切出的动态结果）。
     *
     * 在稳定锭模板基础上把最大堆叠压到 1，并写入 `fresh` 标记与基于 Unix 毫秒的到期时刻
     * （`now + expiryTicks * 50`），到期 / 退出合成界面 / 丢掷即引爆。
     */
    fun freshIngot(): ItemStack =
        ingotTemplate().apply {
            setData(DataComponentTypes.MAX_STACK_SIZE, 1)
            editPersistentDataContainer { pdc ->
                pdc.set(VmuKeys.UNSTABLE_FRESH, PersistentDataType.BYTE, 1)
                pdc.set(
                    VmuKeys.UNSTABLE_EXPIRES_AT,
                    PersistentDataType.LONG,
                    System.currentTimeMillis() + UnstableConfig.settings.expiryTicks.toLong() * 50L,
                )
            }
        }

    /** 是否为不稳定金属锭（含稳定与会爆炸两种形态）。 */
    fun isIngot(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.UNSTABLE_INGOT)

    /**
     * 是否为会爆炸的不稳定金属锭：是不稳定金属锭且带 `UNSTABLE_EXPIRES_AT` 或 `UNSTABLE_FRESH` 标记。
     *
     * 稳定普通锭（注册模板 / 指南领取 / 9 粒合成 / 旧的无标记锭）均为 false，
     * 爆炸管理器的所有入口都只针对易爆锭。
     */
    fun isVolatileIngot(stack: ItemStack?): Boolean {
        if (!isIngot(stack)) return false
        val pdc = stack!!.persistentDataContainer
        return pdc.has(VmuKeys.UNSTABLE_EXPIRES_AT, PersistentDataType.LONG) ||
            (pdc.get(VmuKeys.UNSTABLE_FRESH, PersistentDataType.BYTE) ?: 0.toByte()) != 0.toByte()
    }

    fun hasExpiry(stack: ItemStack?): Boolean =
        isIngot(stack) && stack!!.persistentDataContainer.has(VmuKeys.UNSTABLE_EXPIRES_AT, PersistentDataType.LONG)

    /**
     * 为尚未计时的易爆锭启动倒计时并返回新栈（已计时则原样返回）。
     *
     * 只处理 [isVolatileIngot] 为 true 的锭，稳定普通锭 / 指南模板原样返回，永远不会被计时或引爆。
     * 到期时刻按 Unix 毫秒记录（`now + expiryTicks * 50`），避免依赖服务器 tick 计数，
     * 重启或跨服后仍能正确判断是否到期。
     */
    fun arm(stack: ItemStack): ItemStack {
        if (!isVolatileIngot(stack) || hasExpiry(stack)) return stack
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

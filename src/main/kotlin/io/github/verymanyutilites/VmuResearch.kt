package io.github.verymanyutilites

import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.item.research.Research
import io.github.pylonmc.rebar.registry.RebarRegistry
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 三类研究，每类把同类物品合并解锁。
 */
object VmuResearch {

    fun initialize() {
        register(
            VmuKeys.BUILDING,
            Material.BRICKS,
            cost = 25,
            unlocks = listOf(VmuKeys.ANGEL_BLOCK),
        )
        register(
            VmuKeys.ENVIRONMENT,
            Material.NOTE_BLOCK,
            cost = 25,
            unlocks = listOf(VmuKeys.SOUND_MUFFLER),
        )
        register(
            VmuKeys.FARMING,
            Material.WHEAT_SEEDS,
            cost = 50,
            unlocks = listOf(VmuKeys.WATERING_CAN, VmuKeys.WATERING_CAN_REINFORCED),
        )
    }

    private fun register(
        key: NamespacedKey,
        icon: Material,
        cost: Long,
        unlocks: List<NamespacedKey>,
    ) {
        // 只解锁实际注册成功的物品，避免因注册失败产生悬空 key。
        val valid = unlocks.filter { it in RebarRegistry.ITEMS }.toSet()
        if (valid.isEmpty()) return
        Research(
            key = key,
            itemTemplate = ItemStackBuilder.rebar(icon, key).build(),
            name = Component.translatable("verymanyutilites.research.${key.key}"),
            cost = cost,
            unlocks = valid,
        ).register()
    }
}

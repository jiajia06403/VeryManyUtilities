package io.github.verymanyutilities.shears

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.util.getPreferredTool
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * 精密剪刀的共用判定逻辑：可采集判定（纯函数）与 Shift+右键冷却。
 */
object PrecisionShearsRules {

    /** 与 ExU 原版一致：按效率附魔等级 0..5 取冷却 tick {20,16,12,8,4,0}。 */
    private val COOLDOWN_TICKS = intArrayOf(20, 16, 12, 8, 4, 0)

    /** 冷却记录所属世界（`World#getUID` 字符串）。 */
    private val COOLDOWN_WORLD_KEY: NamespacedKey by lazy {
        NamespacedKey(VeryManyUtilitiesAddon.instance, "shears_cooldown_world")
    }

    /** 冷却到期时刻（`world.gameTime`，当前时刻 <= 到期时刻时仍在冷却）。 */
    private val COOLDOWN_UNTIL_KEY: NamespacedKey by lazy {
        NamespacedKey(VeryManyUtilitiesAddon.instance, "shears_cooldown_until")
    }

    fun isPrecisionShears(stack: ItemStack?): Boolean =
        RebarItem.isRebarItem(stack, VmuKeys.PRECISION_SHEARS)

    /**
     * 可采集判定（左键挖掘、Shift+右键瞬间破坏、掉落入包共用）。
     *
     * 语义 = 「石质工具及以下能采集的方块 + 原版剪刀能采集的方块」：
     * 1. 排除空气、液体以及 hardness < 0 的不可破坏方块（基岩 / 屏障 / 传送门等）；
     * 2. 排除需要铁级或钻石级工具的方块（`NEEDS_IRON_TOOL` / `NEEDS_DIAMOND_TOOL`）；
     * 3. 用 Rebar 的 [getPreferredTool] 按 `MINEABLE_*` + `NEEDS_*` 推断最低工具等级：
     *    - 返回 null：空手 / 剪刀即可采集（泥土、沙子、树叶、羊毛、蜘蛛网、植物等），允许；
     *    - `WOODEN_*`：木级（即无需特定等级），允许；
     *    - `STONE_*`：石级（如铁矿石、铜矿石、青金石矿等），允许；
     *    - `IRON_*` / `DIAMOND_*`：铁级 / 钻石级，排除。
     *
     * 注意：不能用 `Block#isPreferredTool` 判定等级——它只判断工具类型是否为该方块的首选工具，
     * 不反映采集等级（会把需要钻石镐的黑曜石误判为可采集）。
     */
    fun canHarvest(type: Material): Boolean {
        if (!type.isBlock || type.isAir) return false
        // 水 / 熔岩 / 气泡柱；含水方块由 [canHarvest] 的 Block 重载用 Block#isLiquid 排除。
        if (type == Material.WATER || type == Material.LAVA || type == Material.BUBBLE_COLUMN) return false
        if (type.getHardness() < 0f) return false
        // 显式排除铁级 / 钻石级，防止未归入 MINEABLE_* 的方块被 getPreferredTool 判成 null。
        if (Tag.NEEDS_DIAMOND_TOOL.isTagged(type) || Tag.NEEDS_IRON_TOOL.isTagged(type)) return false
        val required = type.getPreferredTool() ?: return true
        val name = required.name
        return name.startsWith("WOODEN_") || name.startsWith("STONE_")
    }

    fun canHarvest(block: Block): Boolean {
        if (block.isLiquid) return false
        return canHarvest(block.type)
    }

    /** 当前物品的冷却 tick 数：效率附魔等级 0..5 对应 {20,16,12,8,4,0}。 */
    fun cooldownTicks(stack: ItemStack): Int {
        val level = stack.getEnchantmentLevel(Enchantment.EFFICIENCY).coerceIn(0, COOLDOWN_TICKS.lastIndex)
        return COOLDOWN_TICKS[level]
    }

    /**
     * 冷却是否结束（对应原版 `check()`）：
     * - 未记录过破坏，或记录的世界与当前世界不同 → 冷却结束并清理 PDC（换维度 / 换世界即结束）；
     * - 世界相同：原版为 `记录时刻 + 冷却 < 当前 gameTime` 才算结束，
     *   这里保存 `until = 记录时刻 + 冷却`，即 `world.gameTime > until` 时结束。
     */
    fun isReady(stack: ItemStack, world: World): Boolean {
        val pdc = stack.persistentDataContainer
        val storedWorld = pdc.get(COOLDOWN_WORLD_KEY, PersistentDataType.STRING) ?: return true
        val until = pdc.get(COOLDOWN_UNTIL_KEY, PersistentDataType.LONG) ?: return true
        if (storedWorld != world.uid.toString()) {
            clearCooldown(stack)
            return true
        }
        if (world.gameTime > until) {
            clearCooldown(stack)
            return true
        }
        return false
    }

    /** 记录一次破坏：保存世界 UUID 与到期时刻 `world.gameTime + 冷却`。 */
    fun markUsed(stack: ItemStack, world: World) {
        val until = world.gameTime + cooldownTicks(stack)
        val worldId = world.uid.toString()
        stack.editPersistentDataContainer { pdc ->
            pdc.set(COOLDOWN_WORLD_KEY, PersistentDataType.STRING, worldId)
            pdc.set(COOLDOWN_UNTIL_KEY, PersistentDataType.LONG, until)
        }
    }

    private fun clearCooldown(stack: ItemStack) {
        stack.editPersistentDataContainer { pdc ->
            pdc.remove(COOLDOWN_WORLD_KEY)
            pdc.remove(COOLDOWN_UNTIL_KEY)
        }
    }
}

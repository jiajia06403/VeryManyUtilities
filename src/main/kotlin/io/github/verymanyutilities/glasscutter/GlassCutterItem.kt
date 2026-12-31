package io.github.verymanyutilities.glasscutter

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VmuKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.Tool
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import io.papermc.paper.registry.keys.tags.BlockTypeTagKeys
import io.papermc.paper.registry.set.RegistrySet
import net.kyori.adventure.util.TriState
import org.bukkit.Material
import org.bukkit.Registry
import org.bukkit.Tag
import org.bukkit.attribute.Attribute
import org.bukkit.block.BlockType
import org.bukkit.inventory.ItemStack

/**
 * 玻璃切割刀（Glass Cutter，ExU2）。
 *
 * - 最大堆叠 1、最大耐久 250（对齐 ExU2 `setMaxStackSize(1)` / `setMaxDamage(250)`）；
 * - 对玻璃类方块（玻璃、染色玻璃、遮光玻璃、玻璃板、染色玻璃板等）的采掘速度为 4，
 *   并且视为「适合采集」的工具、每次破坏方块消耗 1 点耐久（对应 ExU2 `getStrVsBlock` 4.0F /
 *   `canHarvestBlock` / `onBlockDestroyed`）；
 * - 破坏玻璃时由 [GlassCutterListener] 让它掉落方块自身（等价于 ExU2 破坏玻璃时临时附加精准采集）；
 * - 不消耗附魔光效（对齐 ExU2 `hasEffect=false`）。
 *
 * 基材用铁剑：没有右键特殊行为（不像剪刀会剪羊毛 / 刻南瓜），且默认就是最大堆叠 1、耐久 250；
 * 构造时去掉武器攻击力 / 攻速属性与 WEAPON 组件，使它只是一把「工具」。
 */
class GlassCutterItem(stack: ItemStack) : RebarItem(stack) {

    companion object {
        /** 最大耐久（ExU2：250）。 */
        const val DURABILITY = 250

        /** 采掘玻璃类方块的速度（ExU2：4.0F）。 */
        const val GLASS_MINING_SPEED = 4.0f

        /** 每破坏一个硬度非 0 的方块消耗的耐久（ExU2 `onBlockDestroyed`：消耗 1）。 */
        const val BLOCK_DURABILITY_DAMAGE = 1

        /**
         * 玻璃板类方块：原版 `minecraft:impermeable` 标签只含完整玻璃块（玻璃 / 16 色染色玻璃 / 遮光玻璃），
         * 不含玻璃板，因此按材质名单独识别（`GLASS_PANE` 与 16 色 `*_STAINED_GLASS_PANE`）。
         */
        private fun isGlassPaneName(name: String): Boolean =
            name == "GLASS_PANE" || name.endsWith("_GLASS_PANE")

        /** 玻璃板方块的注册表 key 列表（用于给它们加上与完整玻璃块相同的采掘规则）。 */
        private val PANE_KEYS: List<TypedKey<BlockType>> by lazy {
            Material.values()
                .filter { isGlassPaneName(it.name) }
                .map { TypedKey.create(RegistryKey.BLOCK, it.key) }
        }

        /** 注册模板：铁剑基材，耐久 250、堆叠 1，玻璃类方块速度 4 / 正确采集 / 每次耗 1 耐久。 */
        fun newCutter(): ItemStack =
            ItemStackBuilder.rebar(Material.IRON_SWORD, VmuKeys.GLASS_CUTTER)
                .durability(DURABILITY)
                .set(DataComponentTypes.TOOL, glassTool())
                .removeAttributeModifiers(Attribute.ATTACK_DAMAGE)
                .removeAttributeModifiers(Attribute.ATTACK_SPEED)
                .unset(DataComponentTypes.WEAPON)
                .build()

        /**
         * 采掘规则：
         * - `minecraft:impermeable` 标签（完整玻璃块）→ 速度 4、适合采集；
         * - 全部玻璃板 → 同样的速度 4、适合采集；
         * - 其余方块走默认速度 1；`damage_per_block = 1` 对任意硬度非 0 的方块生效。
         */
        private fun glassTool(): Tool {
            val builder = Tool.tool()
                .damagePerBlock(BLOCK_DURABILITY_DAMAGE)
                .defaultMiningSpeed(1.0f)
                .addRule(Tool.rule(Registry.BLOCK.getTag(BlockTypeTagKeys.IMPERMEABLE), GLASS_MINING_SPEED, TriState.TRUE))
            if (PANE_KEYS.isNotEmpty()) {
                builder.addRule(Tool.rule(RegistrySet.keySet(RegistryKey.BLOCK, PANE_KEYS), GLASS_MINING_SPEED, TriState.TRUE))
            }
            return builder.build()
        }

        /** 是否为玻璃切割刀（任意耐久 / 附魔 / 改名均算）。 */
        fun isCutter(stack: ItemStack?): Boolean = RebarItem.isRebarItem(stack, VmuKeys.GLASS_CUTTER)

        /**
         * 是否为玻璃类方块：完整玻璃块用原版 `minecraft:impermeable` 标签判断，
         * 玻璃板（`GLASS_PANE`、16 色 `*_STAINED_GLASS_PANE`）与未来可能的 `*_GLASS` 方块按材质名补充判断。
         */
        fun isGlass(material: Material): Boolean {
            if (Tag.IMPERMEABLE.isTagged(material)) return true
            val name = material.name
            return name == "GLASS" || name.endsWith("_GLASS") || isGlassPaneName(name)
        }

        /**
         * 切割一次：耐久 +1。返回扣过耐久的副本（数量恒为 1）；若这一下耗尽耐久（新耐久值达到上限），
         * 返回 null 表示损坏。
         *
         * 不改动传入的 [cutter]（调用方自行决定写回槽位 / 把副本发给玩家）。
         */
        fun useOnce(cutter: ItemStack): ItemStack? {
            val maxDamage = cutter.getDataOrDefault(DataComponentTypes.MAX_DAMAGE, DURABILITY) ?: DURABILITY
            val damage = cutter.getDataOrDefault(DataComponentTypes.DAMAGE, 0) ?: 0
            val next = damage + 1
            if (next >= maxDamage) return null
            val damaged = cutter.clone()
            damaged.amount = 1
            damaged.setData(DataComponentTypes.DAMAGE, next)
            return damaged
        }
    }
}

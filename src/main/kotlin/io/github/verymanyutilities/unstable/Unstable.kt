package io.github.verymanyutilities.unstable

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.pylonmc.rebar.block.RebarBlock
import io.github.verymanyutilities.VmuResearch
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 分割徽章与不稳定金属（ExU 复古）模块入口。
 *
 * 注册：分割徽章（三态）、不稳定金属锭 / 粒 / 莫比乌斯锭、5 件工具、
 * 配方、研究分类（unstable）与指南页，并启动仪式 / 爆炸管理器。
 */
object Unstable {

    fun initialize() {
        registerItems()
        registerBlocks()
        registerResearch()
        registerRecipes()
        registerGuide()

        if (VmuEnabled.isEnabled(VmuKeys.DIVISION_SIGIL)) {
            SigilRitualManager.initialize(VeryManyUtilitiesAddon.instance)
            UnstableRecipeListener.initialize(VeryManyUtilitiesAddon.instance)
        }
        if (VmuEnabled.isEnabled(VmuKeys.UNSTABLE_INGOT)) {
            UnstableExplosionManager.initialize(VeryManyUtilitiesAddon.instance)
        }
    }

    fun shutdown() {
        SigilRitualManager.shutdown()
        UnstableExplosionManager.shutdown()
    }

    private fun registerItem(key: NamespacedKey, register: () -> Unit) {
        if (VmuEnabled.isEnabled(key)) register()
    }

    private fun registerItems() {
        // 分割徽章：注册模板即为「已激活 + 满次数」，指南 / 搜索、/rebar give 等
        // 通过 schema.createNewItemStack() 取得的徽章默认满耐久；地牢与凋灵掉落另行构造未激活态。
        registerItem(VmuKeys.DIVISION_SIGIL) {
            RebarItem.register(
                DivisionSigilItem::class.java,
                DivisionSigilItem.stack(DivisionSigilItem.STATE_ACTIVE),
            )
        }

        // 不稳定金属
        registerItem(VmuKeys.UNSTABLE_INGOT) {
            RebarItem.register(
                UnstableIngotItem::class.java,
                ItemStackBuilder.rebar(Material.IRON_INGOT, VmuKeys.UNSTABLE_INGOT)
                    .set(DataComponentTypes.MAX_STACK_SIZE, 1)
                    .build(),
            )
        }
        registerItem(VmuKeys.UNSTABLE_NUGGET) {
            RebarItem.register(
                UnstableNuggetItem::class.java,
                ItemStackBuilder.rebar(Material.GOLD_NUGGET, VmuKeys.UNSTABLE_NUGGET).build(),
            )
        }
        // 莫比乌斯锭：注册模板与配方产物统一由 UnstableMetals.mobiusIngot() 构造。
        registerItem(VmuKeys.MOBIUS_INGOT) {
            RebarItem.register(
                MobiusIngotItem::class.java,
                UnstableMetals.mobiusIngot(),
            )
        }

        // 工具（全部无限耐久）
        registerItem(VmuKeys.HEALING_AXE) {
            RebarItem.register(
                HealingAxeItem::class.java,
                unbreakable(Material.DIAMOND_AXE, VmuKeys.HEALING_AXE).build(),
            )
        }
        registerItem(VmuKeys.DESTRUCTION_PICKAXE) {
            RebarItem.register(
                DestructionPickaxeItem::class.java,
                unbreakable(Material.DIAMOND_PICKAXE, VmuKeys.DESTRUCTION_PICKAXE)
                    .pickaxe(40.0f, 0)
                    .build(),
            )
        }
        registerItem(VmuKeys.EROSION_SHOVEL) {
            RebarItem.register(
                ErosionShovelItem::class.java,
                unbreakable(Material.DIAMOND_SHOVEL, VmuKeys.EROSION_SHOVEL)
                    .shovel(24.0f, 0)
                    .build(),
            )
        }
        registerItem(VmuKeys.REVERSING_HOE) {
            RebarItem.register(
                ReversingHoeItem::class.java,
                unbreakable(Material.DIAMOND_HOE, VmuKeys.REVERSING_HOE)
                    .hoe(8.0f, 0)
                    .build(),
            )
        }
        registerItem(VmuKeys.ETHERIC_SWORD) {
            RebarItem.register(
                EthericSwordItem::class.java,
                unbreakable(Material.DIAMOND_SWORD, VmuKeys.ETHERIC_SWORD)
                    .weapon(attackDamage = 8.0, attackSpeed = 1.6, attackDurabilityDamage = 0, disableShieldSeconds = 0.5f)
                    .build(),
            )
        }
    }

    private fun registerBlocks() {
        // 伪逆仪式核心：以原版信标为物理方块的 Rebar 多方块（无独立物品，破坏退回信标）。
        if (VmuEnabled.isEnabled(VmuKeys.DIVISION_SIGIL)) {
            RebarBlock.register(RitualBeaconBlock::class.java, Material.BEACON, VmuKeys.RITUAL_BEACON)
        }
    }

    private fun unbreakable(material: Material, key: NamespacedKey): ItemStackBuilder =
        ItemStackBuilder.rebar(material, key).set(DataComponentTypes.UNBREAKABLE)

    private fun registerResearch() {
        VmuResearch.register(
            key = VmuKeys.UNSTABLE,
            icon = Material.PAPER,
            cost = 50,
            unlocks = listOf(
                VmuKeys.DIVISION_SIGIL,
                VmuKeys.UNSTABLE_INGOT,
                VmuKeys.UNSTABLE_NUGGET,
                VmuKeys.MOBIUS_INGOT,
                VmuKeys.HEALING_AXE,
                VmuKeys.DESTRUCTION_PICKAXE,
                VmuKeys.EROSION_SHOVEL,
                VmuKeys.REVERSING_HOE,
                VmuKeys.ETHERIC_SWORD,
            ),
        )
    }

    private fun registerRecipes() {
        UnstableRecipes.initialize()
        val metal = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper(RebarRegistry.ITEMS[VmuKeys.UNSTABLE_INGOT] ?: return))
            .build()
        // 原版材料同样只按材质模糊匹配，避免改名 / 带 LORE / 序列化往返的黑曜石让整条配方匹配失败。
        val obsidian = ItemChoice.builder().addFuzzy(ItemTypeWrapper.Vanilla(Material.OBSIDIAN)).build()

        // 治愈之斧：3 锭 + 2 黑曜石
        registerTool("healing_axe", VmuKeys.HEALING_AXE, listOf("MM ", "MO ", "MO "), metal, obsidian)
        // 毁灭之镐：3 锭 + 2 黑曜石
        registerTool("destruction_pickaxe", VmuKeys.DESTRUCTION_PICKAXE, listOf("MMM", " O ", " O "), metal, obsidian)
        // 侵蚀之铲：1 锭 + 2 黑曜石
        registerTool("erosion_shovel", VmuKeys.EROSION_SHOVEL, listOf("M", "O", "O"), metal, obsidian)
        // 回溯之锄：2 锭 + 2 黑曜石
        registerTool("reversing_hoe", VmuKeys.REVERSING_HOE, listOf("MM", " O", " O"), metal, obsidian)
        // 天域之剑：2 锭 + 1 黑曜石
        registerTool("etheric_sword", VmuKeys.ETHERIC_SWORD, listOf("M", "M", "O"), metal, obsidian)
    }

    private fun registerTool(
        name: String,
        resultKey: NamespacedKey,
        pattern: List<String>,
        metal: ItemChoice,
        obsidian: ItemChoice,
    ) {
        val result = RebarRegistry.ITEMS[resultKey]?.createNewItemStack() ?: return
        val shape = CraftingRecipeShape.of(mutableMapOf('M' to metal, 'O' to obsidian), pattern.toMutableList())
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.EQUIPMENT,
                group = "unstable_tools",
                key = NamespacedKey(VmuKeys.DIVISION_SIGIL.namespace, "crafting/$name"),
            )
        )
    }

    private fun registerGuide() {
        val keys = listOf(
            VmuKeys.DIVISION_SIGIL,
            VmuKeys.UNSTABLE_INGOT,
            VmuKeys.UNSTABLE_NUGGET,
            VmuKeys.MOBIUS_INGOT,
            VmuKeys.HEALING_AXE,
            VmuKeys.DESTRUCTION_PICKAXE,
            VmuKeys.EROSION_SHOVEL,
            VmuKeys.REVERSING_HOE,
            VmuKeys.ETHERIC_SWORD,
        )
        for (key in keys) {
            if (key == VmuKeys.DIVISION_SIGIL) {
                if (!VmuEnabled.isEnabled(VmuKeys.DIVISION_SIGIL)) continue
                // 三种徽章各自展示、各自发放对应状态。
                val active = DivisionSigilItem.stack(DivisionSigilItem.STATE_ACTIVE)
                val inactive = DivisionSigilItem.stack(DivisionSigilItem.STATE_INACTIVE)
                val pseudo = DivisionSigilItem.stack(DivisionSigilItem.STATE_PSEUDO)
                VmuGuide.addButton(SigilGuideButton(active, active))
                VmuGuide.addButton(SigilGuideButton(inactive, inactive))
                VmuGuide.addButton(SigilGuideButton(pseudo, pseudo))
                continue
            }
            VmuGuide.addItem(key)
        }
    }
}

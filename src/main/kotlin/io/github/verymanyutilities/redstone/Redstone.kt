package io.github.verymanyutilities.redstone

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.CraftingRecipeShape
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapedRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuGuide
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VmuResearch
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ShapedRecipe
import org.bukkit.inventory.recipe.CraftingBookCategory

/**
 * 红石模块入口：方块更新检测器、方块更新检测器(高级)、红石钟。
 *
 * 由 [io.github.verymanyutilities.VeryManyUtilitiesAddon] 在物品/方块/配方/研究/指南初始化后调用。
 * 注册顺序：物品 → 方块 → 配方 → 研究 → 指南 → 事件监听。
 */
object Redstone {

    /**
     * 三个方块共用的物理材质：原版标靶。
     *
     * 26.3 中标靶方块状态为 `AnaloguePowerable`（power 0..15），且 `BlockBehaviour.getSignal`
     * 默认与方向无关、直接返回 `ownSignal`（标靶为 `OUTPUT_POWER`），不会被邻居更新 / 随机刻重置，
     * 因此 `power = 15` 时对六个方向都发射 15 级弱充能，可同时充当红石钟 / BUD 的输出源。
     */
    private val MATERIAL: Material = Material.TARGET

    fun initialize() {
        registerItems()
        registerBlocks()
        registerRecipes()
        registerResearch()
        registerGuide()
        if (listOf(VmuKeys.BUD, VmuKeys.BUD_ADVANCED, VmuKeys.REDSTONE_CLOCK, VmuKeys.TPS_METER)
                .any { VmuEnabled.isEnabled(it) }
        ) {
            RedstoneListener.initialize(VeryManyUtilitiesAddon.instance)
        }
    }

    // ------------------------------------------------------------------
    // 物品
    // ------------------------------------------------------------------

    private fun registerItems() {
        registerItem(BudItem::class.java, VmuKeys.BUD)
        registerItem(AdvancedBudItem::class.java, VmuKeys.BUD_ADVANCED)
        registerItem(RedstoneClockItem::class.java, VmuKeys.REDSTONE_CLOCK)
    }

    private fun registerItem(itemClass: Class<out RebarItem>, key: NamespacedKey) {
        if (!VmuEnabled.isEnabled(key)) return
        // 物品模板为标靶方块物品；withBlock 让右键放置时生成对应的 Rebar 方块。
        RebarItem.register(itemClass, ItemStackBuilder.rebar(MATERIAL, key).build()).withBlock(key)
    }

    // ------------------------------------------------------------------
    // 方块
    // ------------------------------------------------------------------

    private fun registerBlocks() {
        if (VmuEnabled.isEnabled(VmuKeys.BUD)) {
            RebarBlock.register(BudBlock::class.java, MATERIAL, VmuKeys.BUD)
        }
        if (VmuEnabled.isEnabled(VmuKeys.BUD_ADVANCED)) {
            RebarBlock.register(AdvancedBudBlock::class.java, MATERIAL, VmuKeys.BUD_ADVANCED)
        }
        if (VmuEnabled.isEnabled(VmuKeys.REDSTONE_CLOCK)) {
            RebarBlock.register(RedstoneClockBlock::class.java, MATERIAL, VmuKeys.REDSTONE_CLOCK)
        }
    }

    // ------------------------------------------------------------------
    // 配方（产物必须在物品注册之后从 RebarRegistry.ITEMS 取）
    // ------------------------------------------------------------------

    private fun registerRecipes() {
        registerBudRecipe()
        registerAdvancedBudRecipe()
        registerRedstoneClockRecipe()
    }

    /**
     * 普通 BUD：`SRS / SPS / STS`
     * S=石头、R=红石粉、P=粘性活塞、T=红石火把（ExU 原版材料）。
     */
    private fun registerBudRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.BUD]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey("bud"), result)
            .shape(
                "SRS",
                "SPS",
                "STS",
            )
            .setIngredient('S', Material.STONE)
            .setIngredient('R', Material.REDSTONE)
            .setIngredient('P', Material.STICKY_PISTON)
            .setIngredient('T', Material.REDSTONE_TORCH)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    /**
     * 高级 BUD：`SBS / BDB / SBS`
     * S=石头、B=红石块、D=普通 BUD（ExU 原版材料）。
     *
     * 普通 BUD 是 Rebar 自定义物品，必须用 `ItemChoice` 模糊匹配；
     * 原版材料同样按材质模糊匹配（与 [io.github.verymanyutilities.unstable.Unstable] 的配方风格一致）。
     */
    private fun registerAdvancedBudRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.BUD_ADVANCED]?.createNewItemStack() ?: return
        val bud = RebarRegistry.ITEMS[VmuKeys.BUD] ?: return
        val stone = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper.Vanilla(Material.STONE))
            .build()
        val redstoneBlock = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper.Vanilla(Material.REDSTONE_BLOCK))
            .build()
        val budChoice = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper(bud))
            .build()
        val shape = CraftingRecipeShape.of(
            mutableMapOf('S' to stone, 'B' to redstoneBlock, 'D' to budChoice),
            mutableListOf("SBS", "BDB", "SBS"),
        )
        ShapedRecipeType.addRecipe(
            ShapedRebarRecipe(
                shape = shape,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.REDSTONE,
                group = "",
                key = recipeKey("bud_advanced"),
            )
        )
    }

    /**
     * 红石钟：`RSR / STS / RSR`
     * R=红石粉、S=石头、T=红石火把（ExU 原版材料）。
     */
    private fun registerRedstoneClockRecipe() {
        val result = RebarRegistry.ITEMS[VmuKeys.REDSTONE_CLOCK]?.createNewItemStack() ?: return
        val recipe = ShapedRecipe(recipeKey("redstone_clock"), result)
            .shape(
                "RSR",
                "STS",
                "RSR",
            )
            .setIngredient('R', Material.REDSTONE)
            .setIngredient('S', Material.STONE)
            .setIngredient('T', Material.REDSTONE_TORCH)
        ShapedRecipeType.addRecipe(ShapedRebarRecipe.fromVanilla(recipe))
    }

    private fun recipeKey(name: String): NamespacedKey =
        NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")

    // ------------------------------------------------------------------
    // 研究 / 指南
    // ------------------------------------------------------------------

    /** 红石分类研究：一次解锁 BUD、高级 BUD、红石钟、TPS 计量器、扫描仪。 */
    private fun registerResearch() {
        VmuResearch.register(
            VmuKeys.REDSTONE,
            icon = Material.REDSTONE,
            cost = 50,
            unlocks = listOf(
                VmuKeys.BUD,
                VmuKeys.BUD_ADVANCED,
                VmuKeys.REDSTONE_CLOCK,
                VmuKeys.TPS_METER,
                VmuKeys.SCANNER,
            ),
        )
    }

    private fun registerGuide() {
        VmuGuide.addItem(VmuKeys.BUD)
        VmuGuide.addItem(VmuKeys.BUD_ADVANCED)
        VmuGuide.addItem(VmuKeys.REDSTONE_CLOCK)
        VmuGuide.addItem(VmuKeys.SCANNER)
    }
}

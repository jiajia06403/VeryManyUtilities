package io.github.verymanyutilities.lasso

import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.recipe.ingredient.FluidOrItem
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRebarRecipe
import io.github.pylonmc.rebar.recipe.vanilla.ShapelessRecipeType
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.recipe.CraftingBookCategory
import java.util.function.Predicate

/**
 * 诅咒套索模块入口（仅注册物品、配方与监听；研究 / 指南由主入口统一登记）。
 *
 * 配方（ExU2 `XU2Entries.goldenLasso.addRecipes`，均为无序合成）：
 * - 黄金套索（空） + 凋灵骷髅头颅 → 诅咒套索；
 * - 黄金套索（空） + 邪恶点滴 → 诅咒套索（仅当邪恶点滴已注册时登记）。
 *
 * 两条配方都只接受**空的**黄金套索（`LASSO_ENTITY` 为空），避免把装有生物的黄金套索连同生物一起合掉；
 * 黄金套索与邪恶点滴是 Rebar 自定义物品，用 `ItemChoice` 模糊匹配（原版头颅用材质模糊匹配）。
 */
object CursedLasso {

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.CURSED_LASSO)) return
        registerItem()
        registerRecipes()
        CursedLassoListener.initialize(VeryManyUtilitiesAddon.instance)
    }

    private fun registerItem() {
        RebarItem.register(CursedLassoItem::class.java, CursedLassoItem.newLasso())
    }

    private fun registerRecipes() {
        val result = RebarRegistry.ITEMS[VmuKeys.CURSED_LASSO]?.createNewItemStack() ?: return
        val golden = RebarRegistry.ITEMS[VmuKeys.GOLDEN_LASSO] ?: return

        // 只匹配空的黄金套索：装有生物的套索不应被当作合成材料消耗掉。
        val goldenChoice = ItemChoice.builder()
            .addPredicate(
                ItemTypeWrapper(golden),
                Predicate<ItemStack> { stack -> GoldenLassoItem.isLasso(stack) && !GoldenLassoItem.hasEntity(stack) },
            )
            .build()

        val skullChoice = ItemChoice.builder()
            .addFuzzy(ItemTypeWrapper.Vanilla(Material.WITHER_SKELETON_SKULL))
            .build()
        registerShapeless("cursed_lasso_wither_skull", result, listOf(goldenChoice, skullChoice))

        // 邪恶点滴由另一个模块注册；未注册时只保留凋灵骷髅头颅配方。
        RebarRegistry.ITEMS[VmuKeys.DROP_OF_EVIL]?.let { dropOfEvil ->
            val dropChoice = ItemChoice.builder()
                .addFuzzy(ItemTypeWrapper(dropOfEvil))
                .build()
            registerShapeless("cursed_lasso_drop_of_evil", result, listOf(goldenChoice, dropChoice))
        }
    }

    private fun registerShapeless(name: String, result: ItemStack, ingredients: List<ItemChoice>) {
        val key = NamespacedKey(VeryManyUtilitiesAddon.instance, "crafting/$name")
        ShapelessRecipeType.addRecipe(
            ShapelessRebarRecipe(
                ingredients = ingredients,
                result = FluidOrItem.Item(result),
                category = CraftingBookCategory.MISC,
                group = "",
                key = key,
            )
        )
    }
}

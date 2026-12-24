package io.github.verymanyutilities.torch

import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.RebarItem
import io.github.verymanyutilities.formatNumber
import net.kyori.adventure.text.Component
import org.bukkit.inventory.ItemStack
import java.util.Locale

/** 卓越火炬物品（名称与 lore 使用语言文件中的 `item.magnum_torch.name/lore`）。 */
class MagnumTorchItem(stack: ItemStack) : RebarItem(stack) {

    /** ExU 风格：卓越火炬只能放在方块的正上方，不能贴墙 / 贴顶。 */
    override fun prePlace(context: BlockCreateContext): Boolean {
        if (context !is BlockCreateContext.PlayerPlace) return true
        val event = context.event
        return event.blockPlaced.y - event.blockAgainst.y == 1
    }

    override fun getPlaceholders(): List<RebarArgument> {
        val settings = MagnumTorchConfig.settings
        return listOf(
            RebarArgument.of("horizontal_radius", formatNumber(settings.horizontalRadius)),
            RebarArgument.of("vertical_radius", formatNumber(settings.verticalRadius)),
            RebarArgument.of("shape", Component.translatable(
                "verymanyutilities.message.magnum_torch.shape.${settings.shape.name.lowercase(Locale.ROOT)}"
            )),
        )
    }
}

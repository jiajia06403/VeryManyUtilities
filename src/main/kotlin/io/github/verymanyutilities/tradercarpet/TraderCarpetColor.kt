package io.github.verymanyutilities.tradercarpet

import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material
import org.bukkit.NamespacedKey

/**
 * 商人地毯的 16 种染料颜色（对应 Utilitarian 的全部 DyeColor）。
 *
 * 物理载体为同色原版地毯，物品与方块共用对应的 Rebar key：
 * - 普通：`trader_carpet_<id>`
 * - 陷阱：`trapped_trader_carpet_<id>`
 *
 * @property id 用于 key 与语言文件的颜色段（与 `DyeColor#getSerializedName` 一致）。
 * @property carpet 同色原版地毯材质。
 * @property zhName 中文颜色名。
 * @property enName 英文颜色名。
 */
internal enum class TraderCarpetColor(
    val id: String,
    val carpet: Material,
    val zhName: String,
    val enName: String,
) {
    WHITE("white", Material.WHITE_CARPET, "白色", "White"),
    ORANGE("orange", Material.ORANGE_CARPET, "橙色", "Orange"),
    MAGENTA("magenta", Material.MAGENTA_CARPET, "品红色", "Magenta"),
    LIGHT_BLUE("light_blue", Material.LIGHT_BLUE_CARPET, "浅蓝色", "Light Blue"),
    YELLOW("yellow", Material.YELLOW_CARPET, "黄色", "Yellow"),
    LIME("lime", Material.LIME_CARPET, "黄绿色", "Lime"),
    PINK("pink", Material.PINK_CARPET, "粉红色", "Pink"),
    GRAY("gray", Material.GRAY_CARPET, "灰色", "Gray"),
    LIGHT_GRAY("light_gray", Material.LIGHT_GRAY_CARPET, "浅灰色", "Light Gray"),
    CYAN("cyan", Material.CYAN_CARPET, "青色", "Cyan"),
    PURPLE("purple", Material.PURPLE_CARPET, "紫色", "Purple"),
    BLUE("blue", Material.BLUE_CARPET, "蓝色", "Blue"),
    BROWN("brown", Material.BROWN_CARPET, "棕色", "Brown"),
    GREEN("green", Material.GREEN_CARPET, "绿色", "Green"),
    RED("red", Material.RED_CARPET, "红色", "Red"),
    BLACK("black", Material.BLACK_CARPET, "黑色", "Black"),
    ;

    fun key(trapped: Boolean): NamespacedKey =
        if (trapped) VmuKeys.trappedTraderCarpet(id) else VmuKeys.traderCarpet(id)
}

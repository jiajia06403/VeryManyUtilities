package io.github.verymanyutilities.dropofevil

import io.github.pylonmc.rebar.item.RebarItem
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.github.verymanyutilities.VmuEnabled
import io.github.verymanyutilities.VmuKeys
import org.bukkit.Material

/**
 * 邪恶点滴（Drop of Evil，ExU2 物品 `dropofevil`）模块入口。
 *
 * 仅注册物品与监听器（凋灵骷髅掉落 + 右键腐化）；无合成配方（它会被诅咒套索等配方使用）。
 * 按需求不实现「重构的刷怪笼」（右击刷怪笼保持原版行为）。
 * 研究（期望并入 `cursed` 分类）与指南（期望加入根页）由主入口统一登记。
 */
object DropOfEvil {

    /**
     * 基材：未安装专属资源包时回退为原版墨囊外观（ExU2 贴图为深色小滴状，与墨囊最接近）；
     * 安装资源包后由 `custom_model_data` 路由到专属模型，与基材无关。
     */
    private val MATERIAL = Material.INK_SAC

    fun initialize() {
        if (!VmuEnabled.isEnabled(VmuKeys.DROP_OF_EVIL)) return
        val plugin = VeryManyUtilitiesAddon.instance

        RebarItem.register(
            DropOfEvilItem::class.java,
            ItemStackBuilder.rebar(MATERIAL, VmuKeys.DROP_OF_EVIL).build(),
        )

        DropOfEvilListener.initialize(plugin)
    }
}

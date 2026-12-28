package io.github.verymanyutilities

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.verymanyutilities.block.AngelBlockBlock
import io.github.verymanyutilities.block.RainMufflerBlock
import io.github.verymanyutilities.block.SoundMufflerBlock
import org.bukkit.Material

object VmuBlocks {

    fun initialize() {
        // 物品与方块材质必须一致（Rebar 的放置校验）。
        if (VmuEnabled.isEnabled(VmuKeys.ANGEL_BLOCK)) {
            RebarBlock.register(AngelBlockBlock::class.java, Material.BLACK_WOOL, VmuKeys.ANGEL_BLOCK)
        }
        if (VmuEnabled.isEnabled(VmuKeys.SOUND_MUFFLER)) {
            RebarBlock.register(SoundMufflerBlock::class.java, Material.WHITE_WOOL, VmuKeys.SOUND_MUFFLER)
        }
        if (VmuEnabled.isEnabled(VmuKeys.RAIN_MUFFLER)) {
            RebarBlock.register(RainMufflerBlock::class.java, Material.LIGHT_BLUE_WOOL, VmuKeys.RAIN_MUFFLER)
        }
    }
}

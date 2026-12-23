package io.github.verymanyutilites

import io.github.pylonmc.rebar.block.RebarBlock
import io.github.verymanyutilites.block.AngelBlockBlock
import io.github.verymanyutilites.block.RainMufflerBlock
import io.github.verymanyutilites.block.SoundMufflerBlock
import org.bukkit.Material

object VmuBlocks {

    fun initialize() {
        // 物品与方块材质必须一致（Rebar 的放置校验）。
        RebarBlock.register(AngelBlockBlock::class.java, Material.QUARTZ_BLOCK, VmuKeys.ANGEL_BLOCK)
        RebarBlock.register(SoundMufflerBlock::class.java, Material.WHITE_WOOL, VmuKeys.SOUND_MUFFLER)
        RebarBlock.register(RainMufflerBlock::class.java, Material.LIGHT_BLUE_WOOL, VmuKeys.RAIN_MUFFLER)
    }
}

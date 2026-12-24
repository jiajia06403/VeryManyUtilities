package io.github.verymanyutilites

import io.github.pylonmc.rebar.addon.RebarAddon
import io.github.verymanyutilites.block.AngelBlockBreakListener
import io.github.verymanyutilites.castle.CastleDoor
import io.github.verymanyutilites.castle.CastleDoorManager
import io.github.verymanyutilites.compressed.CompressedBlocks
import io.github.verymanyutilites.cursed.CursedEarth
import io.github.verymanyutilites.cursed.CursedEarthManager
import io.github.verymanyutilites.spikes.Spikes
import io.github.verymanyutilites.spikes.SpikesManager
import io.github.verymanyutilites.trash.TrashCan
import io.github.verymanyutilites.unstable.Unstable
import io.github.verymanyutilites.sound.RainMufflerManager
import io.github.verymanyutilites.sound.SoundMufflerManager
import io.github.verymanyutilites.torch.MagnumTorch
import io.github.verymanyutilites.torch.MagnumTorchManager
import org.bukkit.Material
import org.bukkit.plugin.java.JavaPlugin
import java.util.Locale

/**
 * 插件入口。
 *
 * 注册顺序与 RebarIllumination 一致：物品 → 方块 → 配方 → 研究 → 指南。
 */
class VeryManyUtilitesAddon : JavaPlugin(), RebarAddon {

    companion object {
        lateinit var instance: VeryManyUtilitesAddon
            private set
    }

    override val javaPlugin: JavaPlugin
        get() = this

    override val defaultLanguage: Locale
        get() = Locale.ENGLISH

    override val material: Material
        get() = Material.QUARTZ_BLOCK

    override fun onEnable() {
        instance = this
        registerWithRebar()

        server.pluginManager.registerEvents(AngelBlockBreakListener, this)
        SoundMufflerManager.initialize(this)
        RainMufflerManager.initialize(this)

        VmuItems.initialize()
        VmuBlocks.initialize()
        VmuRecipes.initialize()
        VmuResearch.initialize()
        VmuGuide.initialize()

        // 各功能模块自带物品/方块/配方/研究/指南页注册。
        CompressedBlocks.initialize()
        TrashCan.initialize()
        MagnumTorch.initialize()
        Spikes.initialize()
        CursedEarth.initialize()
        CastleDoor.initialize()
        Unstable.initialize()
    }

    override fun onDisable() {
        SoundMufflerManager.shutdown()
        RainMufflerManager.shutdown()
        MagnumTorchManager.shutdown()
        CastleDoorManager.shutdown()
        SpikesManager.shutdown()
        CursedEarthManager.shutdown()
        Unstable.shutdown()
    }
}

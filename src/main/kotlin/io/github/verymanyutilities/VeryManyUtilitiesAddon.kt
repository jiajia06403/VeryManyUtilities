package io.github.verymanyutilities

import io.github.pylonmc.rebar.addon.RebarAddon
import io.github.verymanyutilities.bedrockium.Bedrockium
import io.github.verymanyutilities.block.AngelBlockBreakListener
import io.github.verymanyutilities.castle.CastleDoor
import io.github.verymanyutilities.castle.CastleDoorManager
import io.github.verymanyutilities.compressed.CompressedBlocks
import io.github.verymanyutilities.cursed.CursedEarth
import io.github.verymanyutilities.cursed.CursedEarthManager
import io.github.verymanyutilities.dropofevil.DropOfEvil
import io.github.verymanyutilities.glasscutter.GlassCutter
import io.github.verymanyutilities.legacy.LegacyDataMigration
import io.github.verymanyutilities.lasso.CursedLasso
import io.github.verymanyutilities.lasso.GoldenLasso
import io.github.verymanyutilities.redstone.Redstone
import io.github.verymanyutilities.scanner.Scanner
import io.github.verymanyutilities.snad.Snad
import io.github.verymanyutilities.snad.SnadManager
import io.github.verymanyutilities.spikes.Spikes
import io.github.verymanyutilities.spikes.SpikesManager
import io.github.verymanyutilities.trowel.Trowel
import io.github.verymanyutilities.trash.TrashCan
import io.github.verymanyutilities.unstable.Unstable
import io.github.verymanyutilities.sound.RainMufflerManager
import io.github.verymanyutilities.sound.SoundMufflerManager
import io.github.verymanyutilities.torch.MagnumTorch
import io.github.verymanyutilities.torch.MagnumTorchManager
import io.github.verymanyutilities.tpsmeter.TpsMeter
import io.github.verymanyutilities.tradercarpet.TraderCarpet
import io.github.verymanyutilities.tradercarpet.TraderCarpetManager
import io.github.verymanyutilities.trading.TradingPost
import io.github.verymanyutilities.util.ResourcePackFallbacks
import org.bukkit.Material
import org.bukkit.event.HandlerList
import org.bukkit.plugin.java.JavaPlugin
import java.util.Locale

/**
 * 插件入口。
 *
 * 注册顺序与 RebarIllumination 一致：物品 → 方块 → 配方 → 研究 → 指南。
 */
class VeryManyUtilitiesAddon : JavaPlugin(), RebarAddon {

    companion object {
        lateinit var instance: VeryManyUtilitiesAddon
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
        VmuEnabled.initialize()

        if (VmuEnabled.isEnabled(VmuKeys.ANGEL_BLOCK)) {
            HandlerList.unregisterAll(AngelBlockBreakListener)
            server.pluginManager.registerEvents(AngelBlockBreakListener, this)
        }
        if (VmuEnabled.isEnabled(VmuKeys.SOUND_MUFFLER)) SoundMufflerManager.initialize(this)
        if (VmuEnabled.isEnabled(VmuKeys.RAIN_MUFFLER)) RainMufflerManager.initialize(this)

        // 最早注册：在 Rebar 读取区块 / 玩家数据之前把 0.1.0 旧命名空间（verymanyutilites）迁移到新命名空间。
        LegacyDataMigration.initialize(this)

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
        // 邪恶点滴：需先于诅咒套索（诅咒套索的第二条配方依赖其已注册）与 cursed 研究。
        DropOfEvil.initialize()
        CastleDoor.initialize()
        Unstable.initialize()
        Bedrockium.initialize()

        // TPS 计量器：需先于红石研究注册，便于并入 redstone 分类解锁列表。
        TpsMeter.initialize()

        // 扫描仪：需先于红石研究注册，便于并入 redstone 分类解锁列表。
        Scanner.initialize()

        // 红石模块：BUD / 高级 BUD / 红石钟 / 扫描仪（自带研究 redstone 与指南登记）。
        Redstone.initialize()

        // 工具：黄金套索（配方依赖天使方块与不稳定金属锭，故放在 Unstable 之后）。
        GoldenLasso.initialize()
        // 玻璃切割刀、瓦刀、诅咒套索（诅咒套索配方依赖黄金套索与邪恶点滴）。
        GlassCutter.initialize()
        Trowel.initialize()
        CursedLasso.initialize()

        VmuResearch.register(
            VmuKeys.TOOLS,
            Material.LEAD,
            cost = 50,
            unlocks = listOf(
                VmuKeys.GOLDEN_LASSO,
                VmuKeys.CURSED_LASSO,
                VmuKeys.GLASS_CUTTER,
                VmuKeys.TROWEL,
            ),
        )
        VmuGuide.addItem(VmuKeys.GOLDEN_LASSO)
        VmuGuide.addItem(VmuKeys.CURSED_LASSO)
        VmuGuide.addItem(VmuKeys.GLASS_CUTTER)
        VmuGuide.addItem(VmuKeys.TROWEL)

        // 诅咒分类：诅咒之土 + 邪恶点滴（任一被禁用时只解锁已注册项）。
        VmuResearch.register(
            VmuKeys.CURSED,
            Material.NETHERRACK,
            cost = 25,
            unlocks = listOf(VmuKeys.CURSED_EARTH, VmuKeys.DROP_OF_EVIL),
        )
        VmuGuide.addItem(VmuKeys.DROP_OF_EVIL)

        // 贸易站：自带物品 / 方块 / 配方 / 研究与指南登记。
        TradingPost.initialize()

        // 子沙：自带物品 / 方块 / 配方 / 研究与指南登记，以及随机刻生长管理器。
        Snad.initialize()

        // 商人地毯：16 色普通 / 陷阱变体，以及商人生成重定向管理器。
        TraderCarpet.initialize()

        // 屏障载体方块（锥刺 / 卓越火炬 / 垃圾桶）的回退展示实体可见性协调器。
        ResourcePackFallbacks.initialize()
    }

    override fun onDisable() {
        ResourcePackFallbacks.shutdown()
        LegacyDataMigration.shutdown()
        SoundMufflerManager.shutdown()
        RainMufflerManager.shutdown()
        MagnumTorchManager.shutdown()
        CastleDoorManager.shutdown()
        SpikesManager.shutdown()
        CursedEarthManager.shutdown()
        Unstable.shutdown()
        Bedrockium.shutdown()
        TradingPost.shutdown()
        SnadManager.shutdown()
        TraderCarpetManager.shutdown()
    }
}

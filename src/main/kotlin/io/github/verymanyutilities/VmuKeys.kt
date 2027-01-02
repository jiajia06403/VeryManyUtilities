package io.github.verymanyutilities

import org.bukkit.NamespacedKey

/**
 * 所有注册表 key 与持久化数据 key 的唯一来源。
 *
 * 统一用 `by lazy`，避免在 `onEnable` 之前访问尚未赋值的插件实例。
 */
object VmuKeys {

    // ---- 物品 / 方块 / 配方 key ----
    val ANGEL_BLOCK: NamespacedKey by lazy { key("angel_block") }
    val SOUND_MUFFLER: NamespacedKey by lazy { key("sound_muffler") }
    val RAIN_MUFFLER: NamespacedKey by lazy { key("rain_muffler") }

    // ---- 研究 / 指南 ----
    /** 指南根页 `utilities`；同时作为分类页的公共前缀来源。 */
    val GUIDE_ROOT: NamespacedKey by lazy { key("utilities") }

    /** 建筑辅助：天使方块等。研究 key 与指南分类页 key 共用。 */
    val BUILDING: NamespacedKey by lazy { key("building") }

    /** 环境控制：消音器等。 */
    val ENVIRONMENT: NamespacedKey by lazy { key("environment") }

    // ---- 压缩方块 ----
    /** 压缩方块分类（研究 / 指南页 key）。 */
    val COMPRESSED: NamespacedKey by lazy { key("compressed") }

    /** 压缩方块：`compressed_<type>_<tier>`，tier 为 1..8。 */
    fun compressed(type: String, tier: Int): NamespacedKey = key("compressed_${type}_$tier")

    // ---- 垃圾桶（物流）----
    val TRASH_CAN: NamespacedKey by lazy { key("trash_can") }
    val TRASH_CAN_FLUID: NamespacedKey by lazy { key("trash_can_fluid") }
    val TRASH_CAN_ENERGY: NamespacedKey by lazy { key("trash_can_energy") }

    /** 物流分类（研究 / 指南页 key）。 */
    val LOGISTICS: NamespacedKey by lazy { key("logistics") }

    // ---- 锥刺（防御）----
    val SPIKES: NamespacedKey by lazy { key("spikes") }

    /** 防御分类（研究 / 指南页 key）。 */
    val DEFENSE: NamespacedKey by lazy { key("defense") }

    /** 锥刺：`spike_<type>`，type ∈ wood / stone / iron / gold / diamond / creative。 */
    fun spike(type: String): NamespacedKey = key("spike_$type")

    /** 锥刺朝向（锥尖方向）持久化 key。 */
    val SPIKE_APEX: NamespacedKey by lazy { key("spike_apex") }

    // ---- 诅咒之土 / 邪恶点滴 ----
    val CURSED_EARTH: NamespacedKey by lazy { key("cursed_earth") }
    val DROP_OF_EVIL: NamespacedKey by lazy { key("drop_of_evil") }

    /** 诅咒之土分类（研究 / 指南页 key，避免与物品 key 重名）。 */
    val CURSED: NamespacedKey by lazy { key("cursed") }

    // ---- 城堡门 ----
    /** 城堡门框架（所有填充变体共用此物品 / 方块 key）。 */
    val CASTLE_DOOR_FRAME: NamespacedKey by lazy { key("castle_door_frame") }

    /** 城堡门分类（研究 / 指南页 key）。 */
    val CASTLE: NamespacedKey by lazy { key("castle") }

    /** 城堡门填入的方块材质（物品 / 方块 PDC，完整方块 ID）。 */
    val CASTLE_DOOR_FILL: NamespacedKey by lazy { key("castle_door_fill") }

    /** 城堡门持久化状态 key。 */
    val CASTLE_DOOR_ACTIVE: NamespacedKey by lazy { key("castle_door_active") }
    val CASTLE_DOOR_VANISHED: NamespacedKey by lazy { key("castle_door_vanished") }
    val CASTLE_DOOR_TRANSITION: NamespacedKey by lazy { key("castle_door_transition") }

    // ---- 卓越火炬 ----
    val MAGNUM_TORCH: NamespacedKey by lazy { key("magnum_torch") }

    // ---- 分割徽章 / 不稳定金属 ----
    /** 分割徽章 / 伪逆徽章（同一物品 key，状态存于 PDC）。 */
    val DIVISION_SIGIL: NamespacedKey by lazy { key("division_sigil") }
    val UNSTABLE_INGOT: NamespacedKey by lazy { key("unstable_ingot") }
    val UNSTABLE_NUGGET: NamespacedKey by lazy { key("unstable_nugget") }
    val MOBIUS_INGOT: NamespacedKey by lazy { key("mobius_ingot") }

    /** 不稳定金属工具（声呐护目镜、建筑之杖按项目排除项不实现）。 */
    val HEALING_AXE: NamespacedKey by lazy { key("healing_axe") }
    val DESTRUCTION_PICKAXE: NamespacedKey by lazy { key("destruction_pickaxe") }
    val EROSION_SHOVEL: NamespacedKey by lazy { key("erosion_shovel") }
    val REVERSING_HOE: NamespacedKey by lazy { key("reversing_hoe") }
    val ETHERIC_SWORD: NamespacedKey by lazy { key("etheric_sword") }

    /** 鬼哭：莫比乌斯锭合成的天域之剑变体。 */
    val KIKOKU: NamespacedKey by lazy { key("kikoku") }

    /** 莫比乌斯锭工具变体（独立物品 key，配方 / 用途页按变体精确区分）。 */
    val MOBIUS_HEALING_AXE: NamespacedKey by lazy { key("mobius_healing_axe") }
    val MOBIUS_DESTRUCTION_PICKAXE: NamespacedKey by lazy { key("mobius_destruction_pickaxe") }
    val MOBIUS_EROSION_SHOVEL: NamespacedKey by lazy { key("mobius_erosion_shovel") }
    val MOBIUS_REVERSING_HOE: NamespacedKey by lazy { key("mobius_reversing_hoe") }

    /** 旧版莫比乌斯工具标记（BYTE 1，新变体模板同样写入；与效率 >= 10 共同用于兼容旧产物）。 */
    val MOBIUS_TOOL: NamespacedKey by lazy { key("mobius_tool") }

    /** 不稳定金属分类（研究 / 指南页 key）。 */
    val UNSTABLE: NamespacedKey by lazy { key("unstable") }

    /** 徽章状态：0 未激活 / 1 已激活 / 2 伪逆。 */
    val SIGIL_STATE: NamespacedKey by lazy { key("sigil_state") }
    /** 徽章剩余使用次数（已激活 256；伪逆无限）。 */
    val SIGIL_USES: NamespacedKey by lazy { key("sigil_uses") }
    /** 不稳定金属锭的引爆时刻（世界 tick）。 */
    val UNSTABLE_EXPIRES_AT: NamespacedKey by lazy { key("unstable_expires_at") }
    /** 不稳定金属锭是否 freshly crafted（关闭合成界面时触发爆炸）。 */
    val UNSTABLE_FRESH: NamespacedKey by lazy { key("unstable_fresh") }
    /** 伪逆仪式生成的增益怪物标记。 */
    val PSEUDO_RITUAL_MOB: NamespacedKey by lazy { key("pseudo_ritual_mob") }
    /** 伪逆仪式怪物归属的玩家 UUID（隔离多个同时进行的仪式）。 */
    val PSEUDO_RITUAL_OWNER: NamespacedKey by lazy { key("pseudo_ritual_owner") }
    /** 伪逆仪式多方块核心（以原版信标为物理方块）。 */
    val RITUAL_BEACON: NamespacedKey by lazy { key("ritual_beacon") }

    // ---- 基岩 / 基岩锭（Bedrockium）----
    /** 基岩：用毁灭之镐打碎原版基岩掉落的材料。 */
    val BEDROCK: NamespacedKey by lazy { key("bedrock") }
    val BEDROCKIUM_INGOT: NamespacedKey by lazy { key("bedrockium_ingot") }
    val BEDROCKIUM_BLOCK: NamespacedKey by lazy { key("bedrockium_block") }

    /** 基岩 / 基岩锭分类（研究 / 指南页 key，同时作为配置文件名 `bedrockium.yml`）。 */
    val BEDROCKIUM: NamespacedKey by lazy { key("bedrockium") }

    // ---- 红石（BUD / 高级 BUD / 红石钟）----
    val BUD: NamespacedKey by lazy { key("bud") }
    val BUD_ADVANCED: NamespacedKey by lazy { key("bud_advanced") }
    val REDSTONE_CLOCK: NamespacedKey by lazy { key("redstone_clock") }
    val TPS_METER: NamespacedKey by lazy { key("tps_meter") }
    val SCANNER: NamespacedKey by lazy { key("scanner") }

    /** 扫描仪当前设定的目标方块（BLOCK_ID 字符串，如 `minecraft:stone`）。 */
    val SCANNER_TARGET: NamespacedKey by lazy { key("scanner_target") }

    /** 扫描仪正面（检测面）朝向（BlockFace 枚举名，如 `UP`；标靶载体无朝向属性，需自行持久化）。 */
    val SCANNER_FACING: NamespacedKey by lazy { key("scanner_facing") }

    /** 红石分类（研究 / 指南页 key）。 */
    val REDSTONE: NamespacedKey by lazy { key("redstone") }

    /** BUD 状态机：0 空闲 / 1 脉冲输出中 / 2 冷却中。 */
    val BUD_MODE: NamespacedKey by lazy { key("bud_mode") }

    /** BUD 当前状态结束时的世界刻（`world.gameTime`）。 */
    val BUD_STATE_UNTIL: NamespacedKey by lazy { key("bud_state_until") }

    /** 红石钟状态机：0 空闲（等待下一次脉冲）/ 1 脉冲输出中 / 2 被外部红石信号禁用。 */
    val REDSTONE_CLOCK_MODE: NamespacedKey by lazy { key("redstone_clock_mode") }

    /** 红石钟下一次计划刻的世界刻（`world.gameTime`）；-1 表示无计划刻。 */
    val REDSTONE_CLOCK_NEXT_TICK: NamespacedKey by lazy { key("redstone_clock_next_tick") }

    /** 红石钟频率（INTEGER）：完整周期 = 2 × 频率 tick，默认 10（20 tick 周期）。 */
    val REDSTONE_CLOCK_RATE: NamespacedKey by lazy { key("redstone_clock_rate") }

    // ---- 工具（黄金套索 / 诅咒套索 / 玻璃切割刀 / 瓦刀）----
    val GOLDEN_LASSO: NamespacedKey by lazy { key("golden_lasso") }
    val CURSED_LASSO: NamespacedKey by lazy { key("cursed_lasso") }
    val GLASS_CUTTER: NamespacedKey by lazy { key("glass_cutter") }
    val TROWEL: NamespacedKey by lazy { key("trowel") }

    /** 被诅咒套索释放过的生物标记（BYTE 1），之后不能再被诅咒套索捕捉。 */
    val CURSED_LASSO_RELEASED: NamespacedKey by lazy { key("cursed_lasso_released") }

    /** 诅咒套索：套索内是「击杀吸收的灵魂」而非可直接放出的生物（BYTE 1，对应原版 NBT_ANIMAL_NOPLACE）。 */
    val CURSED_LASSO_SOUL: NamespacedKey by lazy { key("cursed_lasso_soul") }

    /** 工具分类（研究 / 指南页 key）。 */
    val TOOLS: NamespacedKey by lazy { key("tools") }

    /** 黄金套索：被捕捉生物的快照 NBT 字符串（`EntitySnapshot.getAsString()`）。 */
    val LASSO_ENTITY: NamespacedKey by lazy { key("lasso_entity") }

    /** 黄金套索：被捕捉生物的实体类型 ID（用于 lore 展示，如 `minecraft:cow`）。 */
    val LASSO_ENTITY_TYPE: NamespacedKey by lazy { key("lasso_entity_type") }

    /** 黄金套索：生物的自定义名称（铁砧命名 / 合成台随机命名写入）。 */
    val LASSO_NAME: NamespacedKey by lazy { key("lasso_name") }

    /** 黄金套索：是否已命名过（`1` 时合成台不能再随机改名）。 */
    val LASSO_NAMED: NamespacedKey by lazy { key("lasso_named") }

    // ---- 贸易站 ----
    val TRADING_POST: NamespacedKey by lazy { key("trading_post") }

    /** 贸易分类（研究 / 指南页 key）。 */
    val TRADING: NamespacedKey by lazy { key("trading") }

    // ---- 子沙（农业 / 种植）----
    val SNAD: NamespacedKey by lazy { key("snad") }
    val RED_SNAD: NamespacedKey by lazy { key("red_snad") }
    val SOUL_SNAD: NamespacedKey by lazy { key("soul_snad") }

    /** 农业 / 种植分类（研究 / 指南页 key）。 */
    val FARMING: NamespacedKey by lazy { key("farming") }

    // ---- 商人地毯（16 色 × 普通 / 陷阱）----
    /** 商人地毯分类（研究 / 指南页 key，与 lang 键一致；非配置文件名）。 */
    val TRADER_CARPETS: NamespacedKey by lazy { key("trader_carpets") }

    /** 商人地毯设置文件 key，对应 `settings/trader_carpet.yml`。 */
    val TRADER_CARPET_SETTINGS: NamespacedKey by lazy { key("trader_carpet") }

    /** 普通商人地毯：`trader_carpet_<color>`，color ∈ white / orange / ... / black。 */
    fun traderCarpet(color: String): NamespacedKey = key("trader_carpet_$color")

    /** 陷阱商人地毯：`trapped_trader_carpet_<color>`。 */
    fun trappedTraderCarpet(color: String): NamespacedKey = key("trapped_trader_carpet_$color")

    private fun key(name: String): NamespacedKey = NamespacedKey(VeryManyUtilitiesAddon.instance, name)
}

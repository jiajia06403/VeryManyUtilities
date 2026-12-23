# VeryManyUtilites · 超多实用设备

Rebar 的附属插件，复刻经典模组 **Extra Utilities（ExU）** 的部分内容并加入更多实用物品。

要求：Minecraft / Paper **26.3**、Java **25**、[Rebar](https://github.com/pylonmc/rebar) **0.47.0-26.3**。

## 已实现内容

| 分类 | 物品 | 说明 |
|---|---|---|
| 建筑辅助 | **天使方块** | 可以凭空放置在空中（默认最远 5 格，潜行 3 格）；左键瞬间破坏并直接收入背包。配方：金锭 ×1 + 羽毛 ×2 + 黑曜石 ×1 |
| 环境控制 | **消音器** | 削减半径 8 格内 90% 的音量（单个消音器 ≈ 听感 ×0.1，多个叠乘，同 ExU 1.7.10）；衰减后低于 0.02 的声音完全静音；含方块/实体声音与发射器等本地事件音效，不影响音乐 / 唱片 / 界面；消音时冒出少量黑烟粒子。配方：白色羊毛 ×8 + 音符盒 ×1 |
| 环境控制 | **消音器(仿若无雨)** | 只消除半径 64 格内的雨声与雨粒子，只影响客户端表现、不改变世界天气。配方：白色羊毛 ×8 + 水桶 ×1 |
| 压缩方块 | **压缩方块** | 原始 ExU 的 4 种压缩方块（圆石 / 泥土 / 沙砾 / 沙子 × 1–8 重压缩，共 32 种，可放置）。9 个低一级物品合成 1 个高一级，1 个高一级可拆回 9 个低一级 |
| 物流 | **垃圾桶** | 支持 Pylon 货运系统：六面均可接收货管道 / 相邻货运方块送入的物品并立即销毁；手持物品右键可销毁整组物品。配方：铁锭 ×8 + 漏斗 ×1 |
| 物流 | **垃圾桶(流体)** | 六面流体输入点，接入 Pylon 流体管道后销毁任意流入流体；无右键交互。配方：铁锭 ×8 + 水桶 ×1 |
| 物流 | **垃圾桶(能量)** | 六面受电端口，接入 Pylon 电线后吸收并销毁网络多余电力（消费者优先）；无右键交互。配方：铁锭 ×8 + 红石块 ×1 |
| 防御 | **锥刺** | 复刻 ExU 锥刺的 6 种类型（木 / 石 / 铁 / 金 / 钻石 / 创造）。物理方块是不可见的屏障，可见模型由 9 个展示实体拼成：1 块 1/16 厚的底板 + 8 层逐级收缩的方块，堆叠成四棱锥；可贴地 / 贴墙 / 贴顶放置，锥尖始终朝向点击的那一面。配方 `" S " / "SIS" / "IBI"`（3 剑 + 3 材料 + 1 块 → 4 个）：木锥刺 = 木剑 + 任意木板 + 任意原木；石锥刺 = 石剑 + 圆石 + 压缩圆石；铁 / 金 / 钻石锥刺 = 对应剑 + 对应锭 + 对应块；创造锥刺无配方 |
| 诅咒之土 | **诅咒之土** | 黑暗中无视光照与卓越火把禁刷范围，按当前维度/群系刷怪设定在方块上方快速刷怪；自动向周围泥土蔓延；无法被活塞推动；受光照时停止刷怪并伤害上方生物、有几率燃起火焰，很快变回普通泥土（暂不提供合成配方） |
| 城堡门 | **城堡门框架 / 任意方块城堡门** | 框架与任意完整方块（1×1×1 碰撞箱）合成为「<方块名>城堡门」，单独放入合成格可拆出内部方块退回框架；空手右键或红石触发后，相连的城堡门依次消失，约 4 秒后重新出现（复刻暮色森林 Castle Door）。配方：铁锭 ×8 围成框 → 城堡门框架 |

研究（同类合并）：

- **建筑辅助（building）**：解锁天使方块
- **环境控制（environment）**：解锁消音器、消音器(仿若无雨)
- **压缩方块（compressed）**：解锁全部 32 种压缩方块
- **物流（logistics）**：解锁垃圾桶
- **防御（defense）**：解锁 6 种锥刺
- **诅咒之土（cursed）**：解锁诅咒之土
- **城堡门（castle）**：解锁城堡门框架

指南根页 `utilities` 下按建筑 / 环境 / 压缩方块 / 物流 / 防御 / 诅咒之土 / 城堡门分类展示。

## 与原版 ExU 的差异 / 排除项

按需求不实现：画笔、发电机、管道相关；重度依赖客户端层实现的物品；声呐护目镜、纯色光屏、建筑之杖。洒水壶由 Pylon 实现，本插件不包含。

限制：

- 玩家**自己的脚步声**由客户端本地播放，不经过服务端声音数据包，服务端插件无法拦截；其他玩家与实体的脚步会被正常消音。

## 配置

配置文件位于 `plugins/Rebar/settings/verymanyutilites/`：

| 文件 | 配置项 | 默认值 |
|---|---|---|
| `angel_block.yml` | `reach` / `sneak-reach` | `5.0` / `3.0` |
| `sound_muffler.yml` | `radius` / `reduction` / `mute-threshold` / `particle` / `debug` | `8.0` / `0.9` / `0.02` / `true` / `false` |
| `rain_muffler.yml` | `radius` | `64.0` |
| `spikes.yml` | `interval-ticks` / `particle` / `sound` / `damage.<wood\|stone\|iron\|gold\|diamond\|creative>` | `10` / `true` / `true` / `1.0 / 2.0 / 4.0 / 2.0 / 8.0 / 8000.0` |
| `cursed_earth.yml` | `interval-ticks` / `max-blocks-per-cycle` / `attempts-per-block` / `mob-cap-radius` / `mob-cap` / `light-threshold` / `light-conversion-ticks` / `light-damage` / `fire-chance` / `spread-chance` / `max-spreads-per-cycle` / `use-biome-spawns` / `mobs` | `10` / `32` / `1` / `64.0` / `32` / `7` / `20` / `2.0` / `0.25` / `0.25` / `16` / `true` / `ZOMBIE, SKELETON, CREEPER, SPIDER, WITCH` |

修改后需重启或重载服务器生效。

## 构建

```bash
./gradlew build
```

产物：`build/libs/VeryManyUtilites-<version>.jar`。

## 本地测试

```bash
./gradlew runServer
```

需要先创建 `run/eula.txt` 并写入 `eula=true`。

## 实现说明

- 消音器通过反射在每个在线玩家的 Netty 通道出站方向注入拦截器，改写 `ClientboundSoundPacket` / `ClientboundSoundEntityPacket` 的音量字段，并丢弃消音器范围内的 `ClientboundLevelEventPacket` 本地音效事件（如发射器）；不依赖客户端模组。
- 消音器的衰减按「听感」计算：客户端把单条声音的增益封顶在 1.0（数据包里的 `volume > 1` 只扩大可听范围，不会更响，音符盒固定用 3.0），所以先取有效响度 `min(volume, 1)` 再乘衰减系数，单个消音器即为听感 ×0.1；衰减后低于 `mute-threshold`（默认 0.02）的声音整包丢弃，即完全静音。
- 局限：玩家自己触发的音效（放置/破坏方块、脚步、进食等）由客户端本地播放，不经过服务端声音数据包，服务端无法衰减；要压制这些声音需要客户端模组。
- 消音器(仿若无雨)使用 Paper 单人天气 API `setPlayerWeather(CLEAR)` / `resetPlayerWeather()`，让范围内且正在下雨时的玩家客户端不再渲染雨粒子、不再播放雨声；每 0.5 秒同步一次状态。
- 压缩方块：4 种材料 × 8 级共 32 个可放置方块/物品（共用 `CompressedBlock` / `CompressedBlockItem`），升压 / 降压共 64 条有序配方，配方原料使用精确物品匹配以避免同材质误判（如原版方块与压缩物品）。
- 垃圾桶：`TrashCanBlock` 实现 `CargoRebarBlock`，六个面暴露 `input` 物流组，槽位为永不保存的 `LogisticSlot`（容量无限、写入即丢弃），因此可直接连接 Pylon 货管道或相邻货运方块；物流组不持久化，在 `postInitialise` 中按放置 / 加载两条路径重建。
- 垃圾桶(流体)：`TrashCanFluidBlock` 实现 `FluidRebarBlock`，放置时六面各创建 `INPUT` 流体点，`fluidAmountRequested` 返回无限、`onFluidAdded` 直接丢弃。
- 垃圾桶(能量)：`TrashCanEnergyBlock` 实现 `SimpleElectricRebarBlock`，放置时六面各创建 `ACCEPTOR` 电力端口；`postInitialise` 重新注册 `onAccept` 处理器返回全部传入功率，加载后依然生效。
- 锥刺：复刻 ExU2 `BlockSpike`。`SpikesBlock` 实现 `EntityHolderRebarBlock`，物理方块是不可见的 `BARRIER`，可见模型由 9 个持久化 `BlockDisplay` 拼成——1 块 1/16 厚的底板 + 8 层逐级收缩的方块（缩放后堆叠成四棱锥，锥尖位于方块顶面中心），整体按放置时点击的面旋转；锥尖朝向持久化在方块 PDC（`spike_apex`）。`SpikesManager` 周期扫描触碰锥刺的活体并造成伤害（仙人掌类伤害来源，受护甲 / 抗性减免，无击退）。
  - 各类型效果对齐 ExU2：木锥刺伤害只把生命值削到 1 点（不高于伤害量时不再受伤，永不致死）；石 / 铁锥刺杀死生物时清空经验但保留普通掉落；金锥刺不清空经验；钻石锥刺补发原版战利品表中「仅玩家击杀」的掉落（烈焰棒、蜘蛛眼、绿宝石等）并清空经验；创造锥刺用必杀伤害（无视护甲 / 抗性 / 无敌）秒杀且清空全部掉落。
  - 创造锥刺生存模式下不可破坏，其余锥刺可被玩家挖掘（`BlockDamageEvent` 标记瞬间破坏，走 Rebar 正常掉落流程）。
- 诅咒之土：`CursedEarthManager` 监听 Rebar 方块加载 / 卸载事件维护已加载方块集合，按 `interval-ticks` 周期处理：黑暗（上方亮度 ≤ `light-threshold`）时随机挑选方块，通过反射读取 `NATURAL_MOB_SPAWNS` 环境属性获得当前维度 + 群系的敌对生物刷怪表并按权重/群组数量生成（`use-biome-spawns` 读取失败时回退 `mobs` 列表），不检查附近玩家、不走原版自然刷怪条件（因此无视光照/卓越火把禁刷范围），同时按几率向周围普通泥土蔓延；受到光照时停止刷怪、对站在其上的活体造成 `light-damage` 伤害、按 `fire-chance` 在上方生成火焰，并在持续 `light-conversion-ticks` 后无掉落变回普通泥土（火焰是光源，会继续照亮邻近诅咒之土加速消失）。活塞推动由 Rebar 全局保护并额外显式监听拦截。
- 城堡门：状态机与暮色森林 `CastleDoorBlock` 一致——触发后 `2 + rand(5)` tick（2–6 tick）消失，持续 80 tick，再经 `2 + rand(5)` tick 重新出现（相邻门连锁每级同样等待 `2 + rand(5)` tick，且不区分填充材质，与暮色「所有城堡门一起消失」一致）；仅空手右键或红石（强 / 弱充能均可）触发（与暮色森林一致，只覆写 `useWithoutItem`：手持任意物品时交给原版放置 / 使用流程，无需潜行即可在门上建造）；消失时只把物理方块临时设为结构空位，Rebar 方块数据与状态仍保留在原位（因此仍占用该位置、阻止方块与流体进入），状态与切换时刻持久化在方块 PDC，区块卸载 / 重启后继续恢复。开关门按暮色原始设定播放音效（`block.fire.extinguish` 近似），不生成粒子；消失期间在原位保留一个缩放为 0.125 倍的红色染色玻璃展示实体（经 `EntityHolderRebarBlock` 持久化），重新出现时移除。
  - 红石触发语义与暮色对齐：暮色用 `neighborChanged`（只在邻居变化时检查红石），门自身状态变化不会重复触发；本实现为逐 tick 轮询，因此改为「仅在门完全静止时检测红石上升沿」+「门恢复瞬间重置上升沿判定」，避免门刚恢复就因红石重新通电而再次消失。
  - 填充变体参照 RebarIllumination 换芯：框架与填充方块共用同一物品 / 方块 key，填充材质写入 PDC（`castle_door_fill`），可见时物理方块直接切换为该方块（空框架为铁栏杆），物品名用 `%s城堡门` 拼接方块本地化名称，破坏 / 中键拾取 / WAILA 均按当前填充重建。完整方块按 1×1×1 碰撞箱判定；填入 / 拆出配方在 `PrepareItemCraftEvent` 按矩阵动态重算结果，并在 `CraftItemEvent` 返还旧方块（禁止 shift 批量合成），同方块填入与空框架拆出直接置空结果。旧版 `castle_door_quartz` 仍保留注册，自动回退为石英块填充，拆出或破坏后迁移为新格式。
- 文本：`src/main/resources/lang/zh_CN.yml`、`en.yml`。
- 代码结构参照 [RebarIllumination](https://github.com/rebar-illumination/RebarIllumination)：`VmuKeys` 集中管理 key，`VmuConfig` 集中读取配置，`VmuItems` / `VmuBlocks` / `VmuRecipes` / `VmuResearch` / `VmuGuide` 分别负责注册。

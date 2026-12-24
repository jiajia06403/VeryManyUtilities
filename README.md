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
| 防御 | **卓越火炬** | 复刻 ExU 1.7.10 的 Magnum Torch：以其为中心、水平半径 64 格 / 垂直半径 32 格的椭球范围内**无视光照等级**阻止生物自然生成；只拦截自然刷怪，刷怪笼、刷怪蛋、袭击与诅咒之土不受影响；只能放在实心方块正上方，已生成的生物不会消失；空手右键显示范围并在边界生成粒子。物理方块为屏障，外观由持久化的灵魂火把方块展示实体（非等比缩放形变、亮度 15）呈现。配方 `"RGR" / "GGG" / "OLO"`：金苹果 ×2 + 萤石 ×4 + 信标 ×1 + 橡木原木 ×2 → 卓越火炬 ×1（替代 ExU 的 QED + 药水配方） |
| 诅咒之土 | **诅咒之土** | 黑暗中无视光照与卓越火把禁刷范围，按当前维度/群系刷怪设定在方块上方快速刷怪；自动向周围泥土蔓延；无法被活塞推动；受光照时停止刷怪并伤害上方生物、有几率燃起火焰，很快变回普通泥土（暂不提供合成配方） |
| 城堡门 | **城堡门框架 / 任意方块城堡门** | 框架与任意完整方块（1×1×1 碰撞箱）合成为「<方块名>城堡门」，单独放入合成格可拆出内部方块退回框架；空手右键或红石触发后，相连的城堡门依次消失，约 4 秒后重新出现（复刻暮色森林 Castle Door）。配方：铁锭 ×8 围成框 → 城堡门框架 |
| 分割徽章 / 不稳定金属 | **分割徽章（三态）** | 无法合成：地牢 / 要塞 / 试炼密室宝箱按 8% 概率、凋灵死亡按 5% 概率掉落未激活徽章；从指南 / `/rebar give` 取得的徽章默认「已激活 + 满次数（256）」。午夜（世界时间 18:00±1200 tick）在泥土祭坛（附魔台 + 周围 8 个红石粉 + 外圈泥土 + 露天 + 亮度 ≤7）上宰杀生物即可激活：落雷、周围土地按概率转为诅咒之土、背包内全部未激活徽章变为已激活（256 次使用）。激活后→ ① 祛除附魔（`物品 / 徽章 / 书` 竖列：附魔书指定附魔 -1 级；普通书全部附魔 -1 级并损失 1/4 耐久）；② 在**末地类型维度**：信标为圆心铺 9×9 螺旋（40 红石粉 + 40 绊线），信标四方（距 5 格）各放箱子，要求北箱 12 种（石/玻璃/木炭/金锭/铁锭/熟猪排/牛排/陶瓦/熟鸡肉/绿染料/烤土豆/熟鳕鱼）、东箱 12 种不同效果药水、南箱 12 种（泥土/草方块/沙子/沙砾/粘土 + 煤/铁/金/红石/钻石/绿宝石/青金石矿石）、西箱 12 张不同唱片；手持已激活徽章 Shift+右键信标显示结构进度或 `Everything is prepared.`（首次交互将信标登记为 Rebar `SimpleRebarMultiblock` 多方块核心，之后由 Rebar 校验结构并在未成形时显示幽灵方块）。随后在仪式区域内献祭铁傀儡开阵：清空并摧毁四箱与信标，刷出 100 只带速度 Buff 且锁定玩家的怪物（分批最多 24 只存活）；全部击杀后将背包内第一枚已激活徽章转化为伪逆徽章（无限耐久）；中途死亡或离开末地即失败并清理怪物 |
| 分割徽章 / 不稳定金属 | **不稳定金属锭 / 粒 / 莫比乌斯锭** | 竖列 `I / S / D`（铁锭 + 分割徽章(不消耗) + 钻石）→ 不稳定金属锭（堆叠 1）：**任何来源**（合成、指南发放、容器取出、地面捡起）都会在首次被观测到后启动 **200 tick（10 秒）**倒计时，期间未使用、退出合成界面或丢掷 → 爆炸（**不破坏方块**，半径 3 格内 32767 点无视护甲/抗性/无敌的伤害）；10 秒内用于合成工具则安全。`G / S / D`（金粒替代铁锭）→ 不稳定金属粒（安全、可堆叠 64，9 粒 → 1 个稳定的不稳定金属锭）。伪逆徽章走 `I / S / D` → 莫比乌斯"稳定/不稳定"锭（稳定、可堆叠 64）。所有合成均为动态结果，仅原版工作台/玩家合成格生效 |
| 分割徽章 / 不稳定金属 | **不稳定金属工具（5 件）** | 全部无限耐久、成品稳定不会爆炸。治愈之斧（3 锭 + 2 黑曜石）：手持缓回饥饿、对亡灵 1.5× 伤害并反噬一半、治愈僵尸村民、非亡灵（猫除外）不伤害改为生命恢复粒子；毁灭之镐（3 锭 + 2 黑曜石）：石头类方块瞬间挖穿、其他≈手挖、挖掘不掉落任何物品；侵蚀之铲（1 锭 + 2 黑曜石）：瞬间挖软方块并连带消除上方沙/沙砾、不掉落；回溯之锄（2 锭 + 2 黑曜石）：右键 耕地→泥土 / 泥土→草方块 / 圆石→石头 / 成熟作物→未成熟；天域之剑（2 锭 + 1 黑曜石）：8 点伤害、魔法伤害无视护甲、攻击不耗耐久 |

研究（同类合并）：

- **建筑辅助（building）**：解锁天使方块
- **环境控制（environment）**：解锁消音器、消音器(仿若无雨)
- **压缩方块（compressed）**：解锁全部 32 种压缩方块
- **物流（logistics）**：解锁垃圾桶
- **防御（defense）**：解锁 6 种锥刺、卓越火炬
- **诅咒之土（cursed）**：解锁诅咒之土
- **城堡门（castle）**：解锁城堡门框架
- **分割徽章与不稳定金属（unstable）**：解锁分割徽章、不稳定金属锭 / 粒 / 莫比乌斯锭与 5 件工具

指南根页 `utilities` 下按建筑 / 环境 / 压缩方块 / 物流 / 防御 / 诅咒之土 / 城堡门 / 分割徽章与不稳定金属分类展示。

## 与原版 ExU 的差异 / 排除项

按需求不实现：画笔、发电机、管道相关；重度依赖客户端层实现的物品；声呐护目镜、纯色光屏、建筑之杖、天域玻璃（需要无碰撞方块 / 客户端渲染）。洒水壶由 Pylon 实现，本插件不包含。
分割徽章模块的已知简化：① 伪逆仪式怪物按最多 24 只存活分批生成（带速度 II、锁定仪式主人），击杀计数达到 100 后把背包内第一枚已激活徽章转为伪逆；② 不稳定金属锭的祛附魔配方不校验玩家研究等级；③ 莫比乌斯锭工具变体（效率 X 且不摧毁方块）未单独实现。伪逆仪式的信标为原版方块，仅在末地首次用已激活徽章 Shift+右键时登记为 Rebar 多方块（不登记的信标不参与多方块跟踪）。指南页同时展示未激活 / 已激活满耐久 / 伪逆三种徽章，点击可分别取得对应状态。

限制：

- 消音器与诅咒之土的群系刷怪表通过反射访问 Paper 服务端内部实现，升级 Minecraft / Rebar 版本后可能需要适配。

## 配置

配置文件位于 `plugins/Rebar/settings/verymanyutilites/`：

| 文件 | 配置项 | 默认值 |
|---|---|---|
| `angel_block.yml` | `reach` / `sneak-reach` | `5.0` / `3.0` |
| `sound_muffler.yml` | `radius` / `reduction` / `mute-threshold` / `particle` / `debug` | `8.0` / `0.9` / `0.02` / `true` / `false` |
| `rain_muffler.yml` | `radius` | `64.0` |
| `spikes.yml` | `interval-ticks` / `particle` / `sound` / `damage.<wood\|stone\|iron\|gold\|diamond\|creative>` | `10` / `true` / `true` / `1.0 / 2.0 / 4.0 / 2.0 / 8.0 / 8000.0` |
| `cursed_earth.yml` | `interval-ticks` / `max-blocks-per-cycle` / `attempts-per-block` / `mob-cap-radius` / `mob-cap` / `light-threshold` / `light-conversion-ticks` / `light-damage` / `fire-chance` / `spread-chance` / `max-spreads-per-cycle` / `use-biome-spawns` / `mobs` | `10` / `32` / `1` / `64.0` / `32` / `7` / `20` / `2.0` / `0.25` / `0.25` / `16` / `true` / `ZOMBIE, SKELETON, CREEPER, SPIDER, WITCH` |
| `magnum_torch.yml` | `horizontal-radius` / `vertical-radius` / `shape` / `abort-chunk-spawn` / `boundary-particle` / `debug` | `64.0` / `32.0` / `ellipsoid` / `true` / `true` / `false` |
| `unstable.yml` | `expiry-ticks` / `blast-radius` / `blast-damage` / `dungeon-sigil-chance` / `wither-sigil-chance` / `sigil-uses` / `ritual-light-threshold` / `midnight-window` / `curse-chance-per-sigil` / `pseudo-kill-required` | `200` / `3.0` / `32767.0` / `0.08` / `0.05` / `256` / `7` / `1200` / `0.25` / `100` |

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
- 卓越火炬：`MagnumTorchManager` 在 `PreCreatureSpawnEvent`（LOWEST，实体构造之前）与 `CreatureSpawnEvent`（兜底）中只拦截 `SpawnReason.NATURAL`；命中后取消事件，并按配置调用 `setShouldAbortSpawn(true)` 提前结束该区块本轮剩余刷怪尝试。范围判定以方块中心为原点：椭球 `(dx/h)² + (dy/v)² + (dz/h)² ≤ 1`（可配 `cylinder` / `cuboid`），默认水平半径 64、垂直半径 32。由于 Pre 事件在光照 / 碰撞检查前对每个候选点触发，管理器按 `(世界, 区块)` 预建索引：放置 / 加载时把每根火炬登记到其覆盖的所有区块（半径 64 时约 9×9～10×10 个），查询 O(1) 后仅对少量候选火炬做几何判定。刷怪笼、诅咒之土使用 `SpawnReason.SPAWNER`，袭击 / 刷怪蛋等其它原因不在拦截范围。空手右键由 `MagnumTorchBlock.onInteractedWith` 显示范围信息并在椭球 / 圆柱 / 长方体边界生成 `DUST` 粒子（手持物品时不拦截，方便在火炬上方继续建造）；`prePlace` 限定只能放在实心方块正上方。外观沿用锥刺的 `EntityHolderRebarBlock` 方案：物理方块为 `BARRIER`，持久化 `BlockDisplay`（`Material.SOUL_TORCH` 方块数据，经 `TransformBuilder` 非等比缩放 1.8×2.2×1.8 形变并上移 0.1 格对齐柄底，`brightness(15)` 常亮）负责显示。
- 城堡门：状态机与暮色森林 `CastleDoorBlock` 一致——触发后 `2 + rand(5)` tick（2–6 tick）消失，持续 80 tick，再经 `2 + rand(5)` tick 重新出现（相邻门连锁每级同样等待 `2 + rand(5)` tick，且不区分填充材质，与暮色「所有城堡门一起消失」一致）；仅空手右键或红石（强 / 弱充能均可）触发（与暮色森林一致，只覆写 `useWithoutItem`：手持任意物品时交给原版放置 / 使用流程，无需潜行即可在门上建造）；消失时只把物理方块临时设为结构空位，Rebar 方块数据与状态仍保留在原位（因此仍占用该位置、阻止方块与流体进入），状态与切换时刻持久化在方块 PDC，区块卸载 / 重启后继续恢复。开关门按暮色原始设定播放音效（`block.fire.extinguish` 近似），不生成粒子；消失期间在原位保留一个缩放为 0.125 倍的黄绿色染色玻璃展示实体（经 `EntityHolderRebarBlock` 持久化），重新出现时移除。
  - 红石触发语义与暮色对齐：暮色用 `neighborChanged`（只在邻居变化时检查红石），门自身状态变化不会重复触发；本实现为逐 tick 轮询，因此改为「仅在门完全静止时检测红石上升沿」+「门恢复瞬间重置上升沿判定」，避免门刚恢复就因红石重新通电而再次消失。
  - 填充变体参照 RebarIllumination 换芯：框架与填充方块共用同一物品 / 方块 key，填充材质写入 PDC（`castle_door_fill`），可见时物理方块直接切换为该方块（空框架为铁块），物品名用 `%s城堡门` 拼接方块本地化名称，破坏 / 中键拾取 / WAILA 均按当前填充重建。完整方块按 1×1×1 碰撞箱判定；填入 / 拆出配方在 `PrepareItemCraftEvent` 按矩阵动态重算结果，并在 `CraftItemEvent` 返还旧方块（禁止 shift 批量合成），同方块填入与空框架拆出直接置空结果。
- 分割徽章 / 不稳定金属（`unstable/` 包）：
  - `DivisionSigilItem`：三态共用 `division_sigil` key，状态存 PDC（`sigil_state` 0/1/2、`sigil_uses`）；`getPlaceholders()` 动态输出 `%state%` / `%uses_text%`（未激活时 `%uses_text%` 为空组件），`ITEM_MODEL` 在三态间切换（paper / clock / end_crystal），午夜窗口或已激活时开启附魔光效；`InventoryTickerRebarItem` 每 20 tick 按午夜状态切换发光。
  - `SigilRitualManager`：`LootGenerateEvent` 对 `dungeon` / `stronghold` / `trial_chambers` 宝箱按 8% 注入未激活徽章，`EntityDeathEvent` 对凋灵按 5% 掉落；午夜（`world.time` 距 18000 ≤ `midnight-window`）玩家在祭坛（附魔台 + 8 红石粉 + 2 格外圈泥土 + 露天 + 亮度 ≤7，5×5×5 内搜索）宰杀生物 → 落雷、半径 5 内泥土按 `curse-chance-per-sigil × 激活数` 转为诅咒之土（`BlockStorage.placeBlock`）、背包内全部未激活徽章变为 256 次激活态。伪逆仪式仅限末地类型维度：手持已激活徽章 Shift+右键信标时将其登记为 `RitualBeaconBlock`（`BlockStorage.placeBlock`，不改方块类型）并显示结构 / 祭品进度或 `Everything is prepared.`；四箱要求北 12 种材料 / 东 12 种不同效果药水（按 `POTION_CONTENTS` 效果类型去重）/ 南 12 种（5 基础方块 + 7 种指定矿石）/ 西 12 张不同唱片，按 `%` 去重计数。献祭区域内铁傀儡（需背包内有已激活徽章）开阵：清空并移除四箱与信标核心、刷出最多 24 只存活且带速度 II + 锁定主人的怪物（PDC `pseudo_ritual_mob` / `pseudo_ritual_owner`），击杀满 `pseudo-kill-required`（100）只后把背包内第一枚已激活徽章转为伪逆；玩家死亡、离线或离开末地 / 仪式世界即失败并清理全部仪式怪物。
  - `RitualBeaconBlock`：以原版信标为物理方块的 `SimpleRebarMultiblock` 方块（注册 key `ritual_beacon`，无独立物品，破坏退回信标，`disableBlockTextureEntity = true`，固定朝北）。结构 `MultiblockStructure` 定义 40 个红石线 + 40 个绊线（9×9 螺旋，模板用 `Bukkit.createBlockData("minecraft:redstone_wire")` 字符串解析，仅约束方块类型、忽略连接 / 充能属性）+ 4 个带标签箱子（距信标 5 格，`north_chest` / `east_chest` / `south_chest` / `west_chest`）。未成形时由 Rebar 自动生成幽灵方块提示，成形判定以 `isFormedAndFullyLoaded()` 为准，开阵时通过 `BlockStorage.breakBlock(PluginBreak(..., normallyDrops = false))` 清理多方块缓存与幽灵方块。
  - `UnstableMetals` + `UnstableExplosionManager`：`freshIngot()` 写入 `unstable_fresh` 与 `unstable_expires_at = 当前 tick + 200`；每 5 tick 扫描在线玩家背包与已加载掉落物、`InventoryCloseEvent`（工作台 / 玩家合成格关闭时检查背包与矩阵）、`PlayerDropItemEvent` 三路触发。爆炸用 `Particle.EXPLOSION_EMITTER` + `ENTITY_GENERIC_EXPLODE` 音效，半径内活体用 `DamageType.GENERIC_KILL` 反复施加 `blast-damage`（跳过创造 / 旁观），不调用任何方块破坏逻辑。
  - `UnstableRecipes` + `UnstableRecipeListener`：3 行 1 列形状（任意列偏移均可）的 dummy 配方必须把徽章槽位在 Bukkit 层声明为 `MaterialChoice(PAPER)`（`ExactChoice` 只认未激活模板，已激活 / 伪逆徽章 PDC 不同会匹配失败）；Rebar 层仍用 `ItemChoice.addFuzzy` 精确到 Rebar 物品。`PrepareItemCraftEvent` HIGHEST 按列扫描重算结果（激活 → 不稳定锭/粒，伪逆 → 莫比乌斯锭，未激活 → 置空），并自行校验观众的研究解锁；`CraftItemEvent` MONITOR 扣 1 次 `sigil_uses` 并把更新后的徽章返还背包（放不下则掉落），shift 批量合成对动态配方取消。祛附魔不依赖 Bukkit 配方匹配：任意一列满足「物品 / 已激活徽章 / 书或附魔书」即生效——附魔书指定附魔 -1 级，普通书全部附魔 -1 级并使有耐久物品额外损失 `MAX_DAMAGE / 4`（上限 `MAX_DAMAGE - 1`）。
  - `Unstable`：注册 9 个物品（分割徽章、不稳定锭/粒、莫比乌斯锭、5 件工具，工具均 `UNBREAKABLE`）、5 条工具配方（治愈之斧 `MM/ MO/ MO`、毁灭之镐 `MMM/ O / O `、侵蚀之铲 `M/O/O`、回溯之锄 `MM/ O/ O`、天域之剑 `M/M/O`，M=不稳定锭、O=黑曜石）、`RitualBeaconBlock` 多方块方块（`RebarBlock.register(..., Material.BEACON, VmuKeys.RITUAL_BEACON)`）、研究分类 `unstable` 与指南页。指南页用自定义 `SigilGuideButton`（继承 `AbstractBoundItem`，展示 / 配方 / 研究委托 `ItemButton`，作弊发放按按钮绑定的 `givenStack`）分别展示并发放未激活 / 已激活满耐久 / 伪逆三态徽章。
  - 工具行为（`UnstableToolItems.kt`）：治愈之斧 `InventoryTickerRebarItem` 每 20 tick 回复 1 点饥饿；`EntityDamageByEntityEvent` 中对僵尸村民设 `conversionTime = 1` 直接治愈、对亡灵（僵尸 / 骷髅 / 凋灵 / 幻翼 / 僵尸疣猪兽）伤害 ×1.5 并反噬一半、其他生物取消伤害改生成 `HEART` 粒子。毁灭之镐 `BlockDamageEvent` 对石质方块 `instaBreak`、`BlockBreakEvent` 设 `isDropItems = false`。侵蚀之铲对软方块 `instaBreak`、破坏后向上连锁移除沙 / 沙砾、不掉落。回溯之锄 `PlayerInteractEvent` 右键替换方块或把成熟 `Ageable` 置 age=0。天域之剑取消原伤害改用 `DamageType.MAGIC`（无视护甲）并带防重入集合；工具均无耐久消耗组件，攻击不耗耐久。
- 文本：`src/main/resources/lang/zh_CN.yml`、`en.yml`。
- 代码结构参照 [RebarIllumination](https://github.com/rebar-illumination/RebarIllumination)：`VmuKeys` 集中管理 key，`VmuConfig` 集中读取配置，`VmuItems` / `VmuBlocks` / `VmuRecipes` / `VmuResearch` / `VmuGuide` 分别负责注册。

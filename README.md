# VeryManyUtilites · 超多实用设备

Rebar 的附属插件，复刻经典模组 **Extra Utilities（ExU）** 的部分内容并加入更多实用物品。

要求：Minecraft / Paper **26.3**、Java **25**、[Rebar](https://github.com/pylonmc/rebar) **0.47.0-26.3**。

## 已实现内容

| 分类 | 物品 | 说明 |
|---|---|---|
| 建筑辅助 | **天使方块** | 可以凭空放置在空中（默认最远 5 格，潜行 3 格）；左键瞬间破坏并直接收入背包。配方：金锭 ×1 + 羽毛 ×2 + 黑曜石 ×1 |
| 环境控制 | **消音器** | 削减半径 8 格内 90% 的音量，不影响音乐 / 唱片 / 界面；消音时冒出黑烟粒子；多个消音器可叠加。配方：白色羊毛 ×8 + 音符盒 ×1 |
| 农业辅助 | **洒水壶** | 右键水源装水（不消耗水源）；浇灌 3×3 区域，滋润耕地并加速作物生长；可扑灭火焰、淋湿末影人（不激怒、不瞬移）；每次使用按概率消耗 1 格水，最多 32 格。配方：铁锭 ×4 + 骨粉 + 碗 |
| 农业辅助 | **强化洒水壶** | 无限水量；浇灌 5×5 区域并触发更多随机刻。配方：洒水壶 + 金锭 ×4 + 钻石 ×1 |

研究（同类合并）：

- **建筑辅助（building）**：解锁天使方块
- **环境控制（environment）**：解锁消音器
- **农业辅助（farming）**：解锁洒水壶、强化洒水壶

指南根页 `utilities` 下按建筑 / 环境 / 农业分类展示。

## 与原版 ExU 的差异 / 排除项

按需求不实现：画笔、发电机、管道相关；重度依赖客户端层实现的物品；声呐护目镜、纯色光屏、建筑之杖。

其它差异：

- 洒水壶的岩浆加速未实现；草方块长花未实现（改为对草方块 / 菌丝追加随机刻）。
- 强化洒水壶的配方与"无限水"为本插件自行设计。

## 配置

配置文件位于 `plugins/Rebar/settings/verymanyutilites/`：

| 文件 | 配置项 | 默认值 |
|---|---|---|
| `angel_block.yml` | `reach` / `sneak-reach` | `5.0` / `3.0` |
| `sound_muffler.yml` | `radius` / `reduction` / `particle` / `particle-cooldown-ticks` | `8.0` / `0.9` / `true` / `4` |
| `watering_can.yml` | `capacity` / `use-chance` / `radius` / `growth-ticks` / `refillable` / `infinite` | `32` / `0.25` / `1` / `1` / `true` / `false` |
| `watering_can_reinforced.yml` | 同上 | `1` / `0.0` / `2` / `3` / `false` / `true` |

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

需要先创建 `run/eula.txt` 并写入 `eula=true`。首次运行需联网下载 Paper 运行时；若网络无法访问 Mojang，可将同版本已运行目录的 `run/cache/mojang_26.3.jar` 与 `run/libraries` 复制到本项目的 `run/` 下再执行。`run/` 已加入 `.gitignore`，请勿删除其中的运行时缓存。

## 实现说明

- 消音器通过反射在每个在线玩家的 Netty 通道出站方向注入拦截器，改写 `ClientboundSoundPacket` / `ClientboundSoundEntityPacket` 的音量字段；不依赖客户端模组。
- 文本：`src/main/resources/lang/zh_CN.yml`、`en.yml`。
- 代码结构参照 [RebarIllumination](https://github.com/rebar-illumination/RebarIllumination)：`VmuKeys` 集中管理 key，`VmuConfig` 集中读取配置，`VmuItems` / `VmuBlocks` / `VmuRecipes` / `VmuResearch` / `VmuGuide` 分别负责注册。

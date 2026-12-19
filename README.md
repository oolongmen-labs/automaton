# Automaton · 自动傀儡

纯客户端 Minecraft Java 版 Fabric 模组，把重复性的挖掘和搭建交给一个“看不见的手”：
它不伪造数据包，而是像玩家一样转视角、切工具、对方块按下左键/右键，只是做得更准、更耐心。

> 仅安装在客户端。服务端无需安装，也不会因为装了模组而获得服务端特权；
> 在禁止自动化的服务器上使用可能违反该服务器规则，请自行判断。

## 基本信息

| 项目 | 值 |
| --- | --- |
| 名称 | Automaton（自动傀儡） |
| Mod ID | `automaton` |
| 包名 | `net.oolongmen.automaton` |
| 类型 | 纯客户端（`environment: client`） |
| 当前版本 | 0.2.0 |
| 许可 | MIT |
| 依赖 | Fabric Loader ≥ 0.20.1、Fabric API、Java 25 |
| 适配版本 | 26.1.x / 26.2 / 26.3 / 26.4 |

## 版本与产物

| 目录 | Gradle 项目 | Minecraft | Fabric API | 产物 |
| --- | --- | --- | --- | --- |
| `26.1.x/` | `:v26_1` | 26.1 / 26.1.1 / 26.1.2 | 0.155.5+26.1.2 | `automaton-0.2.0+26.1.2.jar` |
| `26.2/` | `:v26_2` | 26.2 | 0.161.2+26.2 | `automaton-0.2.0+26.2.jar` |
| `26.3/` | `:v26_3` | 26.3 | 0.169.4+26.3 | `automaton-0.2.0+26.3.jar` |
| `26.4/` | `:v26_4` | 26.4 | 0.169.4+26.4 | `automaton-0.2.0+26.4.jar` |

四个子项目共享 `common/` 下的同一份源码，只有极少数跨版本差异放在各自的
`src/main/java/.../compat/` 里（例如 26.3 起 `InputConstants.Type.KEYSYM` 改名为 `KEYBOARD`）。

## 已实现（0.2.0）

- **选区**：`pos1` / `pos2` 两个角点，自动排序、体积上限保护。
- **挖掘选区**：由近到远逐个开挖，可按方块过滤，自动换最合适的工具，平滑转视角。
- **填充选区**：自下而上逐层放置同一种方块，已经是目标方块的格子自动跳过，可断点续建。
- **定向重复搭建**：`wall`（沿方向延伸的竖墙）、`floor`（单格宽地面）、`pillar`（逐格柱体）。
- **任务队列**：多条指令排队执行，支持暂停/继续/停止。
- **安全阀**：打开界面、玩家受伤、离开世界自动暂停或停止；单方块连续失败自动放弃。
- **全背包取料**：放置方块时会从快捷栏和主背包（0-35 槽）一起找，自动换到快捷栏空位。
- **近距离寻路**：目标够不着时自动沿可行走表面走过去（完整方块、楼梯、台阶、栅栏、闭合的栅栏门、
  闭合的活板门等；排除大型垂滴叶和会持续掉血的方块），最多 128 格 / 8192 节点。
- **箱子补料**：可登记多个箱子或木桶，材料不足时按登记顺序依次走过去开箱取料，取完自动关界面。
- **配置**：`config/automaton.json`，也可用指令临时调整动作间隔与选区上限。

## 使用

按键：

- `G`：暂停 / 继续当前任务
- `H`：停止并清空队列

指令（客户端指令，不会发到服务端）：

```text
/automaton pos1
/automaton pos2
/automaton clear
/automaton status
/automaton mine [方块]
/automaton fill <方块>
/automaton build <wall|floor|pillar> <north|south|east|west|up|down> <长度> <高度> <方块>
/automaton chest add [<x> <y> <z>]
/automaton chest list
/automaton chest clear
/automaton delay <0-40>
/automaton volume <1-262144>
/automaton pause | resume | stop
```

示例：在身边向北砌一道 16 格长、3 格高的石砖墙

```text
/automaton build wall north 16 3 stone_bricks
```

示例：把选区内的石头全部挖掉

```text
/automaton pos1
/automaton pos2
/automaton mine stone
```

示例：把两个箱子登记为补料点，之后放置材料不足时会依次前往

```text
/automaton chest add
/automaton chest add ~8 ~ ~
/automaton chest list
```

`chest add` 不带参数时取准星指向的箱子/木桶；带三个参数时支持绝对坐标和 `~` 相对坐标。
只接受普通箱子和木桶，陷阱箱、末影箱不会自动打开。

完整指令说明见 [docs/COMMANDS.md](docs/COMMANDS.md)。

## 构建

需要 JDK 25。

```bash
./gradlew build          # 四个版本全部构建
./gradlew :v26_3:build   # 只构建 26.3
```

产物位于各版本目录的 `build/libs/`。开发环境运行客户端：

```bash
./gradlew :v26_1:runClient
```

## 目录结构

```text
.
├── common/                     # 四个版本共享的源码与资源
│   └── src/main/java/net/oolongmen/automaton/
│       ├── AutomatonClient.java      # 入口：按键、指令、tick
│       ├── bot/                      # 调度器 + 玩家动作适配层
│       ├── command/                  # /automaton 指令
│       ├── config/                   # JSON 配置
│       ├── selection/                # 立方体选区
│       ├── task/                     # 任务接口、队列与具体任务
│       └── util/
├── 26.1.x/ 26.2/ 26.3/ 26.4/   # 每个版本一个 Loom 子项目
│   ├── build.gradle
│   ├── gradle.properties             # 该版本的 MC / Loader / Fabric API 版本
│   └── src/main/                     # fabric.mod.json + 版本专属 compat
├── gradle/version-project.gradle     # 四个子项目共享的构建逻辑
└── docs/                             # 设计、指令、状态文档
```

## 设计文档

实现思路、每个环节为什么这样做、以及后续路线图见 [docs/DESIGN.md](docs/DESIGN.md)。

## 变更记录

- **0.1.0**：建立四版本 Gradle 子母项目；完成任务引擎、选区、挖掘、填充、定向重复搭建、
  客户端指令、按键与配置；通过 26.1.2 / 26.2 / 26.3 / 26.4 四套依赖的本地编译。
- **0.1.1**：挖掘改为按破坏进度判定失败，跳过流体与不可破坏方块，黑曜石不再被误判。
- **0.2.0**：放置材料改为从整个背包（0-35 槽）获取并自动换到快捷栏；新增 A* 寻路，
  够不着目标时自动走过去（完整方块、楼梯、台阶、栅栏、闭合的栅栏门、闭合的活板门等，
  排除大型垂滴叶与伤害方块，上限 128 格 / 8192 节点）；新增箱子/木桶补料，
  支持准星、绝对坐标与 `~` 相对坐标登记，材料不足时按顺序前往并自动开箱取料。

---

# Automaton (English)

A client-side Fabric mod for Minecraft Java Edition that automates repetitive mining and building.
It does not forge packets: it rotates the camera, switches hotbar slots and performs the same
left/right-click interactions a player would, just more patiently.

> Client-side only. The server does not need the mod, and installing it grants no server privileges.
> Using automation may violate the rules of some servers — check before you use it.

## Basics

| Field | Value |
| --- | --- |
| Name | Automaton |
| Mod ID | `automaton` |
| Package | `net.oolongmen.automaton` |
| Side | Client only (`environment: client`) |
| Version | 0.2.0 |
| License | MIT |
| Requires | Fabric Loader ≥ 0.20.1, Fabric API, Java 25 |
| Targets | 26.1.x / 26.2 / 26.3 / 26.4 |

## Version matrix

| Folder | Gradle project | Minecraft | Fabric API | Artifact |
| --- | --- | --- | --- | --- |
| `26.1.x/` | `:v26_1` | 26.1 / 26.1.1 / 26.1.2 | 0.155.5+26.1.2 | `automaton-0.2.0+26.1.2.jar` |
| `26.2/` | `:v26_2` | 26.2 | 0.161.2+26.2 | `automaton-0.2.0+26.2.jar` |
| `26.3/` | `:v26_3` | 26.3 | 0.169.4+26.3 | `automaton-0.2.0+26.3.jar` |
| `26.4/` | `:v26_4` | 26.4 | 0.169.4+26.4 | `automaton-0.2.0+26.4.jar` |

All four subprojects compile the same sources from `common/`. The few genuine API differences live in
each version's `src/main/java/.../compat/` (for example `InputConstants.Type.KEYSYM` became
`KEYBOARD` in 26.3).

## Features (0.2.0)

- **Selection** with `pos1` / `pos2`, automatic min/max ordering and a volume cap.
- **Mine area**: nearest-first, optional block filter, auto tool switching, smooth aiming.
- **Fill area**: bottom-up layer filling, skips blocks that already match, resumable.
- **Directional repeat building**: `wall`, `floor`, `pillar`.
- **Task queue** with pause / resume / stop.
- **Safety valves**: pause when a screen opens, stop on damage or world exit, give up after repeated failures.
- **Whole-inventory sourcing**: block placement searches all 36 slots and swaps the stack into an empty hotbar slot.
- **Short-range pathfinding**: walks to out-of-reach targets over full blocks, stairs, slabs, fences,
  closed fence gates, closed trapdoors and other walkable surfaces (big dripleaf and damaging blocks are
  excluded), up to 128 blocks / 8192 nodes.
- **Chest restocking**: register one or more chests or barrels; when materials run out the bot walks to
  them in order, opens the container, shift-clicks the material into the inventory and closes it.
- **Config** at `config/automaton.json`, plus in-game commands for delay and volume.

## Usage

Keys: `G` toggles pause/resume, `H` stops and clears the queue.

```text
/automaton pos1
/automaton pos2
/automaton clear
/automaton status
/automaton mine [block]
/automaton fill <block>
/automaton build <wall|floor|pillar> <north|south|east|west|up|down> <length> <height> <block>
/automaton chest add [<x> <y> <z>]
/automaton chest list
/automaton chest clear
/automaton chest add [<x> <y> <z>]
/automaton chest list
/automaton chest clear
/automaton delay <0-40>
/automaton volume <1-262144>
/automaton pause | resume | stop
```

Register chests with `chest add` (crosshair target when no coordinates are given, absolute or `~`
relative coordinates otherwise); only plain chests and barrels are accepted.

Example — build a 16×3 stone brick wall to the north:

```text
/automaton build wall north 16 3 stone_bricks
```

## Build

JDK 25 is required.

```bash
./gradlew build          # all four versions
./gradlew :v26_3:build   # only 26.3
```

Artifacts land in each version's `build/libs/`. Run a development client with:

```bash
./gradlew :v26_1:runClient
```

See [docs/DESIGN.md](docs/DESIGN.md) for the architecture and roadmap.

## Changelog

- **0.1.0**: four-version Gradle multi-project; task engine, selection, mining, filling,
  directional repeat building, client commands, keybinds and config; verified against
  26.1.2 / 26.2 / 26.3 / 26.4 dependency sets.
- **0.1.1**: mining failure detection follows destroy progress; fluids and indestructible blocks are
  skipped, so slow blocks such as obsidian are not aborted.
- **0.2.0**: block placement now sources materials from all 36 inventory slots and swaps them into the
  hotbar; added A* pathfinding to out-of-reach targets over walkable surfaces (full blocks, stairs,
  slabs, fences, closed fence gates, closed trapdoors; big dripleaf and damaging blocks excluded,
  capped at 128 blocks / 8192 nodes); added chest/barrel restocking registered by crosshair, absolute
  or `~` relative coordinates, visited in order when materials run out.

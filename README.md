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
| 当前版本 | 0.1.0 |
| 许可 | MIT |
| 依赖 | Fabric Loader ≥ 0.20.1、Fabric API、Java 25 |
| 适配版本 | 26.1.x / 26.2 / 26.3 / 26.4 / 26.4.1（26.4 子项目同时覆盖） |

## 版本与产物

| 目录 | Gradle 项目 | Minecraft | Fabric API | 产物 |
| --- | --- | --- | --- | --- |
| `26.1.x/` | `:v26_1` | 26.1 / 26.1.1 / 26.1.2 | 0.155.5+26.1.2 | `automaton-0.1.0+26.1.2.jar` |
| `26.2/` | `:v26_2` | 26.2 | 0.161.2+26.2 | `automaton-0.1.0+26.2.jar` |
| `26.3/` | `:v26_3` | 26.3 | 0.169.4+26.3 | `automaton-0.1.0+26.3.jar` |
| `26.4/` | `:v26_4` | 26.4 / 26.4.1 | 0.170.1+26.4.1 | `automaton-0.1.0+26.4.1.jar` |

四个子项目共享 `common/` 下的同一份源码，只有极少数跨版本差异放在各自的
`src/main/java/.../compat/` 里（例如 26.3 起 `InputConstants.Type.KEYSYM` 改名为 `KEYBOARD`）。

## 已实现（0.1.0）

- **选区**：`pos1` / `pos2` 两个角点，自动排序、体积上限保护；同一时间只有一个选区，
  两个角点各自覆盖旧值。离开世界或退出游戏时选区自动清空，补料箱子列表保存在配置里不受影响。
- **挖掘选区**：由近到远逐个开挖，可按方块过滤，自动换最合适的工具，平滑转视角。
- **填充选区**：自下而上逐层放置同一种方块，已经是目标方块的格子自动跳过，可断点续建。
- **定向重复搭建**：`wall`（沿方向延伸的竖墙）、`floor`（单格宽地面）、`pillar`（逐格柱体）。
- **任务队列**：多条指令排队执行，支持暂停/继续/停止。
- **安全阀**：打开界面、玩家受伤、离开世界自动暂停或停止；单方块连续失败自动放弃。
- **全背包取料**：放置方块时会从快捷栏和主背包（0-35 槽）一起找，自动换到快捷栏空位。
- **智能选工具**：从整个背包挑对该方块挖掘速度最高、且耐久不低于 1/4 的工具；耐久低于 1/4
  自动换下一把；都不可用时去登记过的箱子补一把耐久超过 1/4 的合适工具。
  箱子也没有时，**徒手就能挖的方块**（泥土、沙子、木头等不需要正确工具的）回退空手挖掘，
  并把手里的坏工具换下避免白掉耐久；必须用正确工具的方块（如石头）才暂停等待处理。
- **不可破坏方块**：基岩、屏障等直接跳过并在聊天栏提示，不会死循环。
- **Baritone 风格寻路**：8 向 A*，可平走/斜走、上跳 1 格、下落 ≤3 格、游泳、攀爬梯子/藤蔓/脚手架；
  挡路时可小规模挖穿（脚/头两格），遇沟可搭桥（消耗背包方块）；搜索每 tick 只算约 6ms，
  跨 tick 继续，不卡帧；最多 128 格 / 8192 节点。选区/搭建范围内部、以及去箱子补料的途中都允许挖穿/搭桥；
  全部任务完成后自动复原地形：拆掉搭的桥、用背包里的同种方块填回挖开的缺口（缺材料或玩家占位时跳过并提示）；
  彻底走不到时任务暂停并提示。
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

示例：挖掉选区内石头的完整流程（选区 → 登记补料箱 → 挖掘 → 手动清箱子）

```text
/automaton pos1
/automaton pos2
/automaton chest add
/automaton mine stone
/automaton chest clear
```

挖掘结束后箱子列表**不会自动清空**，需要手动 `chest clear`；只清箱子，不动选区。
换新选区直接重新 `pos1` / `pos2` 覆盖旧角点即可。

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
./gradlew build          # 全部版本构建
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
├── 26.1.x/ 26.2/ 26.3/ 26.4/   # 每个版本一个 Loom 子项目（26.4 覆盖 26.4/26.4.1）
│   ├── build.gradle
│   ├── gradle.properties             # 该版本的 MC / Loader / Fabric API 版本
│   └── src/main/                     # fabric.mod.json + 版本专属 compat
├── gradle/version-project.gradle     # 所有子项目共享的构建逻辑
└── docs/                             # 设计、指令、状态文档
```

## 文档索引

| 文档 | 内容 | 什么时候看 |
| --- | --- | --- |
| [`docs/DESIGN.md`](docs/DESIGN.md) | 分层架构、每个环节为什么这样做、已知限制、路线图 | 想改实现、判断某个方案可行不可行 |
| [`docs/COMMANDS.md`](docs/COMMANDS.md) | 全部指令与参数、按键、配置项字段 | 用指令、排查“参数写错了” |
| [`docs/STATUS.md`](docs/STATUS.md) | 按链路拆的状态表（✅/🟡/🟠/⛔）、P0–P2 实机测试清单、实测记录 | **发版前**看还有哪些待实机；测完往里填记录 |
| [`docs/VERSIONING.md`](docs/VERSIONING.md) | 版本号规则、递增口径、兼容边界、发版检查清单 | 改号、打 tag、发 Release 之前 |
| [`docs/CHANGELOG_ARCHIVE.md`](docs/CHANGELOG_ARCHIVE.md) | 变更记录的历史归档（按年份分段） | 查“这个功能什么时候加的” |
| [`docs/LICENSE_NOTES.md`](docs/LICENSE_NOTES.md) | 许可、第三方依赖与 Baritone 关系说明、审计方法 | 发版前确认没有引入 copyleft 代码 |

**推荐阅读顺序**：`README` → `COMMANDS` → `DESIGN`（改代码前） → `STATUS`（发版/联调前） → `VERSIONING`（发版时）。

**维护约定**：

- 根目录只放这一份 `README.md` 做索引，不新开“临时说明.md”。
- 一个主题一个文档；跨版本的契约与规则放 `docs/`，安装与使用说明放 README。
- 文档内容变更与代码同一次提交；README 的「变更记录」补一句。
- 新增文档必须同时补本表，写明用途和“什么时候看”。
- **更新日志（变更记录）固定放在文档末尾**，不插在正文中间；新条目加在最上面，只保留最近 20 条，
  多出的整段移到 [`docs/CHANGELOG_ARCHIVE.md`](docs/CHANGELOG_ARCHIVE.md)（按年份分段）。
- 版本号只有 `gradle.properties` 一处来源，规则见 [`docs/VERSIONING.md`](docs/VERSIONING.md)。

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
| Version | 0.1.0 |
| License | MIT |
| Requires | Fabric Loader ≥ 0.20.1, Fabric API, Java 25 |
| Targets | 26.1.x / 26.2 / 26.3 / 26.4 / 26.4.1（26.4 子项目同时覆盖） |

## Version matrix

| Folder | Gradle project | Minecraft | Fabric API | Artifact |
| --- | --- | --- | --- | --- |
| `26.1.x/` | `:v26_1` | 26.1 / 26.1.1 / 26.1.2 | 0.155.5+26.1.2 | `automaton-0.1.0+26.1.2.jar` |
| `26.2/` | `:v26_2` | 26.2 | 0.161.2+26.2 | `automaton-0.1.0+26.2.jar` |
| `26.3/` | `:v26_3` | 26.3 | 0.169.4+26.3 | `automaton-0.1.0+26.3.jar` |
| `26.4/` | `:v26_4` | 26.4 / 26.4.1 | 0.170.1+26.4.1 | `automaton-0.1.0+26.4.1.jar` |

All four subprojects compile the same sources from `common/`. The few genuine API differences live in
each version's `src/main/java/.../compat/` (for example `InputConstants.Type.KEYSYM` became
`KEYBOARD` in 26.3).

## Features (0.1.0)

- **Selection** with `pos1` / `pos2`, automatic min/max ordering and a volume cap.
- **Mine area**: nearest-first, optional block filter, auto tool switching, smooth aiming.
- **Fill area**: bottom-up layer filling, skips blocks that already match, resumable.
- **Directional repeat building**: `wall`, `floor`, `pillar`.
- **Task queue** with pause / resume / stop.
- **Safety valves**: pause when a screen opens, stop on damage or world exit, give up after repeated failures.
- **Whole-inventory sourcing**: block placement searches all 36 slots and swaps the stack into an empty hotbar slot.
- **Smart tool choice**: picks the fastest tool for the block from all 36 slots, ignoring tools below
  25% durability; switches to the next one automatically and restocks a suitable tool above 25% from
  registered chests. When no tool is left, blocks that do not require a correct tool (dirt, sand,
  logs, ...) are mined bare-handed — any worn tool is put away first — and only blocks that need a
  proper tool (stone, ...) pause the task.
- **Unbreakable blocks**: bedrock, barriers and the like are skipped with a chat notice instead of
  looping forever.
- **Baritone-style pathfinding**: 8-direction A* that walks, sprints nothing extra, jumps one block up,
  drops up to 3, swims, and climbs ladders/vines/scaffolding. It can mine through the two blocks at
  feet/head level and bridge gaps with a block from the inventory. Search is sliced to about 6 ms per
  tick, keeps its budget across ticks, and stays within 128 blocks / 8192 nodes. The task's own
  selection/build volume is protected from edits; when no path exists the task pauses with a notice.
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
/automaton delay <0-40>
/automaton volume <1-262144>
/automaton pause | resume | stop
```

Register chests with `chest add` (crosshair target when no coordinates are given, absolute or `~`
relative coordinates otherwise); only plain chests and barrels are accepted.

Standard mining flow: `pos1` → `pos2` → `chest add` (optional, repeatable) → `mine [block]` →
`chest clear`. The chest list is **not** cleared automatically when mining finishes, and it survives
quitting the world; the selection does not — leaving the world clears it, and setting a new corner
simply overwrites the old one.

Example — build a 16×3 stone brick wall to the north:

```text
/automaton build wall north 16 3 stone_bricks
```

## Build

JDK 25 is required.

```bash
./gradlew build          # all versions
./gradlew :v26_3:build   # only 26.3
```

Artifacts land in each version's `build/libs/`. Run a development client with:

```bash
./gradlew :v26_1:runClient
```

## Documentation

| Document | Contents |
| --- | --- |
| [`docs/DESIGN.md`](docs/DESIGN.md) | Layered architecture, rationale per stage, limitations, roadmap |
| [`docs/COMMANDS.md`](docs/COMMANDS.md) | Every command and argument, keybinds, config fields |
| [`docs/STATUS.md`](docs/STATUS.md) | Per-chain status (✅/🟡/🟠/⛔), P0–P2 in-game test checklist, test log |
| [`docs/VERSIONING.md`](docs/VERSIONING.md) | Versioning rules, increment policy, compatibility boundary, release checklist |
| [`docs/CHANGELOG_ARCHIVE.md`](docs/CHANGELOG_ARCHIVE.md) | Archived changelog entries by year |
| [`docs/LICENSE_NOTES.md`](docs/LICENSE_NOTES.md) | License, third-party dependencies, Baritone relationship, audit steps |

Conventions: this `README.md` is the only index; one topic per document; docs change in the same
commit as the code; new documents get a row in the table above. The changelog lives at the very end
of this file, newest first, keeps the last 20 entries, and is written in Chinese only.

---

# 变更记录

> 固定放文档末尾，新条目在最上，只保留最近 20 条；更早的见 [`docs/CHANGELOG_ARCHIVE.md`](docs/CHANGELOG_ARCHIVE.md)。本文件英文部分不含变更记录。

- **文档与版本管理机制**（2026-12-19，不改号）：把组织内统一的仓库机制迁移到本仓库。新增
  [`docs/VERSIONING.md`](docs/VERSIONING.md)（所有版本共用 `gradle.properties` 的 `mod_version`，
  产物自动追加 `+<MC>`，开发线不写 `-SNAPSHOT`，附递增口径、兼容边界与发版检查清单）；
  [`docs/STATUS.md`](docs/STATUS.md) 改为「链路状态与实机测试清单」格式（状态口径
  ✅/🟡/🟠/⛔、逐链路表格、P0–P2 实机清单、实测记录）；新增
  [`docs/CHANGELOG_ARCHIVE.md`](docs/CHANGELOG_ARCHIVE.md)（变更记录超 20 条后归档）。
  README 增加文档索引与维护约定，变更记录移到文档末尾。CI 对齐组织规范：Gradle wrapper 校验、
  `setup-java`/`checkout`/`upload-artifact` 升到当前版本、显式 `permissions: contents: read`；
  新增 `.github/workflows/auto-assign.yml`（新 issue/PR 自动指派维护者），删除旧的
  `.github/auto_assign.yml`；`CODEOWNERS` 改为组织统一维护名单。

- **0.1.0（未发布，正式发版前版本号保持不变）**：四版本 Gradle 子母项目（`26.4` 子项目同时覆盖 26.4 与 26.4.1）；任务引擎、选区、
  挖掘、填充、定向重复搭建、客户端指令、按键与配置；挖掘按破坏进度判定失败；
  放置材料从 0-35 槽获取并自动换到快捷栏；A* 寻路走到够不着的目标（完整方块/楼梯/台阶/
  栅栏/闭合栅栏门/闭合活板门等，排除大型垂滴叶与伤害方块，128 格 / 8192 节点）；
  箱子/木桶补料（准星、绝对坐标、`~` 相对坐标）；全背包选最佳工具、耐久低于 1/4 停用、
  箱子补工具；徒手可挖的方块在无工具时回退空手，需工具的方块才暂停；不可破坏方块跳过并提示；
  寻路升级为 Baritone 风格：8 向 A*、游泳、攀爬、小规模挖穿/搭桥、每 tick 6ms 分帧搜索、
  任务选区/搭建范围保护、补料路径不改地形；走不到时任务暂停并提示；新增 26.4.1 子项目。
- **0.1.0 迭代（当前）**：取消任务区域与补料路径的“禁止改地形”限制，操作范围内也能挖穿/搭桥；
  所有任务完成后自动复原地形（拆掉搭的桥、填回挖开的缺口，背上没有原方块时跳过）；
  `26.4` 与 `26.4.1` 合并为同一个子项目，构建产物改为 `automaton-0.1.0+26.4.1.jar`。
- **0.1.0 迭代（当前）**：明确选区与补料箱子生命周期——单一选区、角点各自覆盖；退出世界自动清选区；
  箱子列表写入配置跨会话保留，挖掘结束后需手动 `chest clear`。

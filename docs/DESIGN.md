# Automaton 制作思路

本文记录“为什么这样实现”，以及继续往下做时可以沿用的路径。当前代码对应 0.1.0（未发布）：
在 0.1.0 骨架之上补了全背包取料、Baritone 风格寻路与箱子补料。

## 1. 定位与边界

- **纯客户端**：入口只有 `ClientModInitializer`，`fabric.mod.json` 声明 `environment: client`，
  不注册服务端入口，也不安装任何 Mixin。
- **不伪造协议**：所有动作都走 `MultiPlayerGameMode` 的公开方法，最终由原版客户端自己发包。
  这样 26.x 改包结构时不需要我们跟着改，服务端看到的也仍是正常的交互序列。
- **不越权**：触及距离、冷却、方块更新全部受原版约束；模组只负责“把重复操作做准”，
  不是穿墙/加速类外挂。

## 2. 分层

```text
指令 / 按键
    │
AutomationEngine（队列、暂停、失败退出、进度）
    │  tick
Task（MineAreaTask / FillAreaTask / BuildRepeatTask）
    │  只调用接口
PlayerActions（canReach / lookAt / breakBlockTick / placeBlock / ensureHeld
               walkTo / restock / halt）
    │
ClientPlayerActions（唯一接触 Minecraft 类的地方）
    ├── WalkController + PathFinder（A* + 原版按键）
    └── RestockController（开箱、shift-click、关箱）
```

好处：

1. 任务层是纯逻辑，换成“假人”实现、做单元测试都不用改；
2. 新增任务只要实现 `Task`，不需要知道 Minecraft 的任何类；
3. 版本差异集中在 `PlayerActions` 实现和 `compat/`，其余代码所有版本共用。

`Task` 的协议非常窄：

```java
TaskStatus tick(TaskContext context);
// RUNNING 继续；DONE 完成；FAILED 交还控制权
```

引擎每个客户端 tick 只推进队首任务一次，任务自己控制“这一 tick 做不做事”，
所以不会出现一帧内挖十个方块的情况。

## 3. 选区

`BlockSelection` 只保存两个 `BlockPos`，提供：

- `min()` / `max()`：任意顺序点选都能得到规范立方体；
- `volume()`：先算体积，再决定是否执行；
- `snapshot(order, origin, limit)`：一次性拍出坐标快照，避免在 tick 里边遍历边改世界。

三种顺序：

| 顺序 | 用途 | 原因 |
| --- | --- | --- |
| `NEAREST` | 挖掘 | 先处理够得着的，减少空转 |
| `BOTTOM_UP` | 填充/搭建 | 下面的方块给上面的提供支撑面 |
| `TOP_DOWN` | 拆楼 | 先拆上层，掉落物不容易被埋 |

默认上限 32768 格，指令里可调。超限直接拒绝，而不是悄悄截断。

## 4. 挖掘

单个方块的流程：

1. 跳过已经是空气的格子（可重复执行），以及流体、基岩这类挖不动的方块；
2. `canReach`：眼睛到方块中心距离 ≤ `player.blockInteractionRange()`；不满足就调用
   `walkTo` 先走过去（见第 9 节），实在走不到才跳过；
3. 视线没对准时先 `lookAt`，这一 tick 不做别的（模拟“先看再挖”）；
4. `startDestroyBlock(pos, side)` 起手，之后每 tick `continueDestroyBlock(pos, side)`；
5. 每次动作后检查 `level.getBlockState(pos).isAir()`，确认真的掉了才前进；
6. 只有“破坏进度停滞”才计失败：进度阶段（0-9）变化就清零，
   连续 `maxBlockRetries` 次没变化才判定任务失败。黑曜石这类慢方块不会被误判。

几个细节：

- `side` 取玩家眼睛相对方块的主轴方向，避免永远打在同一个面上；
- 生存模式从 0-35 槽里选 `getDestroySpeed` 最高、且剩余耐久不低于 1/4 的工具；创造模式跳过；
  耐久低于 1/4 的工具不再参与选择，掉到阈值以下会在下一 tick 自动换下一把；
- 破坏进度由原版维护，模组不做任何加速；
- 掉落物不自动捡：那需要移动，属于下一阶段。

### 工具选择与耐久

- 候选条件：`stack.getDestroySpeed(state) > 1.0`（即对这个方块确实更快），且
  `maxDamage - damage >= maxDamage / 4`；不可损坏物品（`maxDamage == 0`）永远合格。
- 先比速度再比槽位，选中后如果不在快捷栏，用同一套 SWAP 逻辑换到空位/当前选中格。
- 所有候选都低于 1/4 时，调用 `restockTool` 去箱子补一把：箱子按槽位顺序取**第一个**
  “适合该方块且耐久严格大于 1/4”的工具；补到后自动装备。
- 箱子也没有时按方块是否“必须用正确工具”分流：
  - `requiresCorrectToolForDrops() == false`（泥土、沙子、木头等）：回退空手挖掘，先把主手换成
    空手或非耐久物品（避免快坏的工具继续掉耐久），并在聊天栏提示一次；
  - 需要正确工具的方块（石头、矿石等）：任务返回 `PAUSED`，引擎暂停并保留队列，玩家补好工具按 `G` 继续。
- 硬度 `< 0` 的方块（基岩、屏障）在任务层直接跳过，并提示方块名与坐标，不计入连续失败。
- 箱子里取工具时按“第一个合格”而不是“速度最高”，这样玩家在箱子里放的顺序就是优先级。

## 5. 放置

放置比挖掘多两个约束：**手上有材料**、**目标有支撑面**。

1. `hasMaterial`：在 0-35 整个背包里找同种物品；没有就按登记顺序去箱子补料（见第 10 节），
   没有箱子才失败；
2. `ensureHeld`：快捷栏有就直接切；只有主背包有就用原版 SWAP（数字键交换）换到快捷栏，
   优先空位，其次换当前选中格；
3. 在目标方块的六个邻居里找一个碰撞箱非空的方块作为支撑；
4. 命中点取支撑块朝向目标那一面的中心：

   ```text
   hit = center(support) + 0.5 * step(face)
   ```

5. `useItemOn(player, MAIN_HAND, new BlockHitResult(hit, face, support, false))`；
6. 返回 `InteractionResult.consumesAction()` 视为客户端接受，下一 tick 再核对方块是否真的出现。

不直接 `level.setBlock`：那只是改本地世界，服务器会回滚，而且看起来像作弊。

## 6. 定向重复搭建

把“沿方向重复”拆成 **锚点 + 方向 + 截面 + 步数**：

```text
targets = [ anchor + dir * step + crossSectionOffset ... ]  for step in 0..steps-1
```

三种预设：

| 样式 | 每步放什么 | 典型用法 |
| --- | --- | --- |
| `wall` | 一列 `height` 格竖排 | 围墙、挡土墙 |
| `floor` | 一格 | 道路、地板 |
| `pillar` | 一格（方向通常 `up`） | 柱子、桥墩 |

任务开始时一次性展开目标序列，之后逐个放置：

- 已经是目标方块 → 跳过（支持中断后重跑）；
- 不可替换的方块 → 计数跳过，不破坏别人的建筑；
- 超出触及范围 → 先尝试寻路走过去；彻底走不到就暂停并提示，处理路线后按 `G` 继续；
- 材料耗尽 → 先去登记的箱子补料；补不到才失败并保留已完成部分。

## 7. 视角与“像人”

`lookAt` 做的是球坐标反解：

```text
yaw   = degrees(atan2(dz, dx)) - 90
pitch = -degrees(atan2(dy, sqrt(dx² + dz²)))
```

默认开启平滑：每 tick 最多转 35°（水平）/ 25°（垂直），
只有视线与目标夹角小于 `lookToleranceDegrees` 才动手。
配合 `actionDelayTicks`（默认 2 tick）形成接近手速的节奏。

需要的话可以把平滑关掉换取速度，但更容易被反作弊或人工注意到。

## 8. 安全阀

- 打开任意界面（鼠标未锁定）→ 暂停；
- 玩家血量下降 → 停止；
- 离开世界 / 玩家为空 → 停止并清空队列；
- 单方块连续失败 → 任务失败；
- 选区体积上限、动作间隔下限、触及距离全部走配置；
- `H` 键随时紧急停止，队列一并清空。

## 9. 寻路与行走

目标够不着时，任务调用 `walkTo(target)`，返回 `ARRIVED / MOVING / NO_PATH / STUCK`。
内部拆成 **搜索** 与 **执行** 两层，思路与 Baritone 一致，但不复用它的协议和代码：

1. **节点定义**：节点是“脚所在的位置”。地板节点取碰撞箱上表面（台阶 0.5、栅栏 1.5、
   闭合活板门 0.1875 都能表示）；水里、梯子上、挖穿后的空气格按该格底部计算。
2. **可站立判定**：方块有碰撞箱、上表面 0.05–1.5、脚上方两格可通行；显式排除大型垂滴叶
   和岩浆块、仙人掌、营火、细雪、甜浆果丛、凋灵玫瑰等伤害方块。水按“可游泳”单独处理，
   岩浆永远不可通行。
3. **边（动作）**：由 `Moves` 生成，参考 Baritone 的 Movement 分层但只保留纯客户端可执行的动作：
   - 平走 / 斜走（斜走要求两条正交边都空，不切墙角）；
   - 上跳 1 格、下落 ≤3 格；
   - 游泳（水里横向、上浮、爬上岸）；
   - 攀爬（`#minecraft:climbable`：梯子、藤蔓、脚手架）；
   - 挖穿挡路的脚/头两格（要求脚下有地板，硬度 < 0 的方块不挖）；
   - 搭桥（在空档下方放一块方块，前提是背包里有可放置方块）。
4. **A***：二叉堆 + g/f 分数，启发式为 `max(dx,dz) + 0.414*min(dx,dz) + 0.5*dy`。
   每次 `step()` 只花约 6ms，算不完下 tick 继续，避免 128 格搜索卡帧。
   上限仍是 `maxPathDistance=128`、`maxPathNodes=8192`。
5. **保护区**：任务开始时把选区/搭建范围交给寻路，挖穿与搭桥都不允许落在这个盒子里，
   保证“不随意改动正在操作的区域”。去箱子补料的路上关闭挖穿/搭桥 (`setEditing(false)`)。
6. **目标**：站在节点上时眼睛到目标方块中心 ≤ `blockInteractionRange - 0.5`。
7. **执行**：`WalkController` 按节点推进：先挖穿（瞄准方块中心、走原版破坏流程），
   再搭桥（瞄支撑面、右键放置），最后转向 + 按住 `keyUp`；更高时按 `keyJump`，
   水里按 `keyJump` 上浮，梯子上按 `keyJump` 上爬。只改朝向和原版按键，不改速度、不传送。
8. **卡住处理**：单个挖穿/放置节点最多等 200 tick；连续约 3 秒位移小于 0.4 格先重算一次，
   仍失败返回 `NO_PATH`，任务暂停并提示。

为什么不用原版 `PathNavigation`：那是给 `Mob` 用的，客户端玩家没有实体 AI 控制器；
为什么不直接用 Baritone：它的移动与放置走自己的协议栈，且没有 26.4 适配；本模组只走
`MultiPlayerGameMode` 与原版按键，26.1–26.4.1 共用一套源码。

## 10. 箱子补料

材料不足且背包里没有时，`RestockController` 按 `/automaton chest add` 的登记顺序处理：

1. `walkTo(chest)` 走到箱子旁；到不了就换下一个；
2. 视线转向箱子，`useItemOn` 右键打开（原版界面会短暂出现）；
3. 等 `ChestMenu` 出现，逐个 shift-click（`ContainerInput.QUICK_MOVE`）把目标材料移进背包，
   直到数量够本次剩余需求，或箱子里没有该材料；
4. 发送原版 `ServerboundContainerClosePacket` 关闭界面；
5. 材料到手后 `ensureHeld` 再把它换到快捷栏。

细节：

- 只接受普通箱子和木桶，陷阱箱、末影箱不会被自动打开；
- 补料期间引擎跳过“鼠标未锁定就暂停”的检查，否则一开箱就会卡住；
- 取货数量按任务剩余目标数，至少 1 个；背包满时停止并在聊天栏提示；
- 箱子列表持久化在 `config/automaton.json` 的 `chests` 字段。
- 同一个控制器也负责补工具：`restockTool` 传入“适合当前方块且耐久 >1/4”的条件，
  取到后由选工具逻辑自动换到主手。

## 11. 版本适配策略

26.1 是第一个不混淆的版本，Fabric 生态发生了这些变化：

| 变化 | 本项目处理 |
| --- | --- |
| 使用 Mojang 官方名，不再有 Yarn/intermediary | 直接 `minecraft "com.mojang:minecraft:..."`，不写 `mappings` |
| Loom 插件改为 `net.fabricmc.fabric-loom`，无重映射 | 根工程统一解析 Loom 1.20.2，子项目直接 apply |
| `modImplementation` 等配置被移除 | Fabric API 用 `fabricApi.module(...)` 按模块引入 |
| Java 25、Gradle 9.9+ | toolchain 固定 25，wrapper 固定 9.9.4 |
| 按键 API 改名：`KeyBindingHelper` → `KeyMappingHelper` | 使用新包 `fabric-key-mapping-api-v1` |
| 26.3 起 `InputConstants.Type.KEYSYM` → `KEYBOARD` | 各版本 `compat/InputCompat` 提供常量 |
| 26.2 起 `Minecraft.screen` 不再公开 | 用 `mouseHandler.isMouseGrabbed()` 判断界面 |
| 26.3 起 `swing` 签名变化 | 不做手动挥手，交互由 `MultiPlayerGameMode` 负责 |

共享源码 + 极小 compat 层的代价是：**新增版本时先跑一遍 `compileJava`**，
让编译器指出 API 差异，再把差异塞进该版本的 `compat/`，而不是复制整份代码。

## 12. 已知限制

1. **工具阈值固定**：低于 1/4 一律不用，没有“这次先凑合”的手动放行；徒手可挖的方块会回退空手，
   必须用工具的方块才会暂停等玩家换工具。
2. **不做 Baritone 的全部动作**：没有跨缺口跳跃（parkour）、没有船/马、没有 >3 格落差；
   复杂地形下路线可能比 Baritone 保守。
3. **挖穿/搭桥是小规模行为**：只处理脚/头两格、只向下落 3 格以内；遇到基岩、保护区、
   或没有可放置材料时不会强行开路，而是判失败/暂停。
4. **落差限制**：下落超过 3 格不规划，避免摔伤触发 `stopOnDamage`。
5. **箱子只取不放**：不会把多余材料或坏工具存回箱子，也不会整理箱子。
6. **没有蓝图/撤销**：目前只有三种参数化样式，拆错了只能手动补。
7. **服务器差异**：部分服务器会拒绝高频交互或有反作弊，模组不做绕过。

## 13. 路线图

优先级从高到低：

1. **跨缺口跳跃（parkour）**：1–3 格空隙的助跑跳，进一步接近 Baritone 的移动集。
2. **蓝图系统**：定义 JSON/文本格式（相对坐标 → 方块），支持旋转镜像，
   复用现有的放置流水线。
3. **箱子整理**：把多余材料存回指定箱子，支持“取多少放多少”。
4. **撤销/回滚**：记录本次放置与破坏的位置，提供 `/automaton undo`。
5. **多选区分段**：超远距离自动切段、走一段建一段。
6. **状态 HUD**：26.x 的 HUD 改为 `HudElementRegistry`，可以做一个不打断游戏的小面板。

## 14. 验证方式

当前 CI 与本地验证都只做 **编译 + 打包**（五个版本各一次），因为无头环境跑不了客户端。
真机验证建议按下面顺序：

1. 创造模式单人存档：`build floor north 8 1 stone`，确认放置位置与朝向；
2. 生存模式：`mine stone` 小选区，确认工具切换、破坏节奏；
3. 打开背包再关闭：确认任务暂停后能继续；
4. 站到台阶/楼梯/栅栏/闭合活板门上：确认寻路能把这些面当路；
5. 把材料只放主背包：确认放置时会自动换到快捷栏；
6. 登记一个装石头的箱子，站远一点执行 `build`：确认会先走过去开箱、取料、关箱再继续；
7. 用墙把目标围死：确认寻路失败时有明确提示，而不是原地转圈。

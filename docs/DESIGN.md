# Automaton 制作思路

本文记录“为什么这样实现”，以及继续往下做时可以沿用的路径。代码只覆盖 0.1.0 的骨架，
但每个环节都留了扩展点。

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
PlayerActions（canReach / lookAt / breakBlockTick / placeBlock / ensureHeld）
    │
ClientPlayerActions（唯一接触 Minecraft 类的地方）
```

好处：

1. 任务层是纯逻辑，换成“假人”实现、做单元测试都不用改；
2. 新增任务只要实现 `Task`，不需要知道 Minecraft 的任何类；
3. 版本差异集中在 `PlayerActions` 实现和 `compat/`，其余代码四版本共用。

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
2. `canReach`：眼睛到方块中心距离 ≤ `player.blockInteractionRange()`，不满足就跳过；
3. 视线没对准时先 `lookAt`，这一 tick 不做别的（模拟“先看再挖”）；
4. `startDestroyBlock(pos, side)` 起手，之后每 tick `continueDestroyBlock(pos, side)`；
5. 每次动作后检查 `level.getBlockState(pos).isAir()`，确认真的掉了才前进；
6. 只有“破坏进度停滞”才计失败：进度阶段（0-9）变化就清零，
   连续 `maxBlockRetries` 次没变化才判定任务失败。黑曜石这类慢方块不会被误判。

几个细节：

- `side` 取玩家眼睛相对方块的主轴方向，避免永远打在同一个面上；
- 生存模式自动换到 `getDestroySpeed` 最高的快捷栏物品；创造模式跳过；
- 破坏进度由原版维护，模组不做任何加速；
- 掉落物不自动捡：那需要移动，属于下一阶段。

## 5. 放置

放置比挖掘多两个约束：**手上有材料**、**目标有支撑面**。

1. `hasMaterial`：快捷栏里找到同种物品，否则任务失败（创造模式也需要手上真的有方块）；
2. `ensureHeld`：把对应槽位切到主手；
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
- 超出触及范围 → **直接失败**，而不是留一个洞；提示玩家靠近后重跑；
- 材料耗尽 → 失败并保留已完成部分。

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

## 9. 版本适配策略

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

## 10. 已知限制

1. **没有寻路**：够不着的方块会被跳过（挖掘）或让任务失败（搭建）。需要玩家自己走近。
2. **没有自动补料**：只从快捷栏取方块，背包里有但没拿到手上不会用。
3. **没有蓝图**：目前只有三种参数化样式，复杂建筑还不能导入。
4. **没有撤销**：拆错了只能手动补。
5. **服务器差异**：部分服务器会拒绝高频交互或有反作弊，模组不做绕过。

## 11. 路线图

优先级从高到低：

1. **行走与站位**：用 `KeyMapping.setDown` 驱动前进/跳跃，把“够不着”变成“走过去”；
   需要简单的可达性判断与卡住检测。
2. **蓝图系统**：定义 JSON/文本格式（相对坐标 → 方块），支持旋转镜像，
   复用现有的放置流水线。
3. **补料**：打开背包把方块移到快捷栏（需要模拟容器点击），或从附近箱子取。
4. **撤销/回滚**：记录本次放置与破坏的位置，提供 `/automaton undo`。
5. **多选区分段**：超远距离自动切段、走一段建一段。
6. **状态 HUD**：26.x 的 HUD 改为 `HudElementRegistry`，可以做一个不打断游戏的小面板。

## 12. 验证方式

当前 CI 与本地验证都只做 **编译 + 打包**（四个版本各一次），因为无头环境跑不了客户端。
真机验证建议按下面顺序：

1. 创造模式单人存档：`build floor north 8 1 stone`，确认放置位置与朝向；
2. 生存模式：`mine stone` 小选区，确认工具切换、破坏节奏；
3. 打开背包再关闭：确认任务暂停后能继续；
4. 故意站远：确认搭建任务会失败并提示，而不是留洞。

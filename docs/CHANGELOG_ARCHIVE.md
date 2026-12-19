# 变更记录归档（Automaton）

README「变更记录」只保留最近 20 条，更早的整段移到这里，按年份分段。新增归档时往对应年份末尾追加。

## 2026

- 2026-12-14：初始化 Automaton 四版本 Gradle 子母项目（`26.1.x` / `26.2` / `26.3` / `26.4`，Mod ID `automaton`，包名 `net.oolongmen.automaton`，`environment: client`，MIT）：根工程统一解析 Loom 1.20.2，四个子项目共享 `common/` 源码，差异只在各自 `compat/`；JDK 25；26.1 起游戏不再混淆，用 Mojang 官方名、不写 mappings，`modImplementation` 移除，Fabric API 改走 `fabricApi.module(...)` 按模块引入（base / key-mapping / command-api-v2 / lifecycle-events-v1）。首批能力：`pos1`/`pos2` 选区（默认上限 32768，`/automaton volume` 可调 1–262144）、`mine [方块]`、`fill <方块>`、`build <wall|floor|pillar> <六方向> <长度> <高度> <方块>`、任务队列暂停/继续/停止、动作栏进度、安全阀（开界面暂停、受伤停止、离开世界清空、单方块连续失败放弃）。

- 2026-12-14：修复挖掘任务的失败判定——改为按**破坏进度**判定，不再按“方块是否还在”硬等；流体与不可破坏方块直接跳过，避免在基岩/水里死循环。

- 2026-12-19：补料与移动链路成型（并入未发布的 0.1.0）。全背包取料（扫描 0–35 槽，主背包材料用 SWAP 换到快捷栏空位）；四向 A* 寻路（128 格 / 8192 节点，可站立面含完整方块、楼梯、台阶、栅栏、闭合栅栏门、闭合活板门，排除大型垂滴叶与伤害方块，按键行走 + 卡住重算）；箱子补料 `chest add|list|clear`（准星/绝对/`~` 相对坐标，只接受箱子与木桶，按登记顺序前往 shift-click 取料）；`/automaton delay <0–40>`。README 补中英双语与版本矩阵，新增设计文档与指令参考。

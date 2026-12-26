# 许可与第三方代码说明

## 本项目

Automaton 以 **MIT** 许可发布（见根目录 [`LICENSE`](../LICENSE)）。四个版本子项目
共用 `common/` 下的同一份源码，没有引入任何闭源或 copyleft 代码。

## 与 Baritone 的关系

寻路功能在设计上参考了 Baritone 的公开思路（目标抽象、移动动作分类、跨 tick 分帧搜索），
但**没有使用 Baritone 的任何代码、资源或运行时依赖**：

- 仓库内没有 `baritone` 包名、类名、常量或配置键的复制；
- `build.gradle` / `gradle.properties` 中没有 Baritone 依赖；
- 产出的 jar 中只有 `net.oolongmen.automaton` 与 Minecraft/Fabric API 的类，不打包 Baritone；
- 所有寻路代码（`bot/path/PathFinder`、`Moves`、`PathStep`、`Walkability`、`WalkController`）
  均为本仓库独立编写，接口只使用 Minecraft 原版 `MultiPlayerGameMode` 与按键输入。

Baritone 采用 **LGPL-3.0**。LGPL 约束的是对其代码的复制、修改、链接与再分发；本项目属于
**独立实现**（independent implementation），不构成对其代码的衍生或链接，因此本项目仍可按 MIT 发布。
文档与注释中出现 “Baritone” 仅用于说明设计参考与能力对比（nominative use），不表示隶属或代码来源。

> 说明：以上是工程层面的依赖与代码来源审计，不构成法律意见；正式商用发布前如需完全确认，
> 建议由法务复核。

## 运行时依赖的许可证

| 组件 | 许可证 |
| --- | --- |
| Minecraft（客户端） | Mojang 最终用户许可协议 |
| Fabric Loader | Apache-2.0 |
| Fabric API | Apache-2.0 |
| Gradle / Loom | Apache-2.0 |

这些依赖由玩家/构建环境提供，不随本模组的 jar 再分发。

## 审计方法

```bash
# 1) 源码与构建脚本里不应出现 Baritone 的包名/依赖
grep -rni "baritone" --include='*.java' --include='*.gradle' --include='*.properties' .

# 2) 依赖树里不应有 baritone
./gradlew :v26_4:dependencies --configuration compileClasspath

# 3) 产出的 jar 里不应有 baritone 的类
unzip -l 26.4/build/libs/automaton-0.1.0+26.4.jar | grep -i baritone
```

三条命令均应无输出（第 1 条只会命中注释/文档中的说明性文字，见上）。

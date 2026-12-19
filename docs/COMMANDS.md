# 指令参考

所有指令都是客户端指令：不发送到服务端，因此不需要管理员权限，也不会出现在服务端日志里。

## 选区

| 指令 | 说明 |
| --- | --- |
| `/automaton pos1` | 把玩家脚下的方块设为角点 1 |
| `/automaton pos2` | 把玩家脚下的方块设为角点 2 |
| `/automaton clear` | 清空选区 |
| `/automaton status` | 查看状态、当前任务、队列长度、选区体积 |

角点顺序随意，内部会自动取最小/最大坐标。选区体积超过上限时，挖掘/填充会被拒绝。

## 任务

| 指令 | 说明 |
| --- | --- |
| `/automaton mine` | 挖掉选区内所有非空气方块 |
| `/automaton mine <方块>` | 只挖指定方块，例如 `/automaton mine stone` |
| `/automaton fill <方块>` | 用指定方块填满选区，自下而上 |
| `/automaton build <样式> <方向> <长度> <高度> <方块>` | 朝指定方向重复搭建 |
| `/automaton pause` | 暂停当前任务 |
| `/automaton resume` | 继续 |
| `/automaton stop` | 停止并清空队列 |

### build 参数

样式：

- `wall`：每一步放一列竖墙，高度由 `<高度>` 决定；
- `floor`：每一步放一格，铺成一条线；
- `pillar`：每一步放一格，方向通常用 `up` 做竖直柱。

方向：`north`、`south`、`east`、`west`、`up`、`down`。

长度范围 1–4096，高度范围 1–64。

示例：

```text
/automaton build wall north 16 3 stone_bricks
/automaton build floor east 32 1 oak_planks
/automaton build pillar up 8 1 quartz_block
```

起点：水平方向从玩家旁边一格开始；`up` 从头顶上方两格开始；`down` 从脚下一格开始。

方块名支持 `minecraft:` 前缀，也支持省略命名空间。

## 箱子补料

| 指令 | 说明 |
| --- | --- |
| `/automaton chest add` | 把准星指向的箱子/木桶加入补料列表 |
| `/automaton chest add <x> <y> <z>` | 按坐标添加，支持绝对坐标和 `~` / `~5` 相对坐标 |
| `/automaton chest list` | 按顺序列出已登记的箱子 |
| `/automaton chest clear` | 清空列表 |

只接受普通箱子和木桶。材料不足时按登记顺序依次前往，走到后自动打开界面、把目标材料
shift-click 进背包，再自动关闭界面继续任务。最多登记 32 个。

```text
/automaton chest add
/automaton chest add 120 64 -35
/automaton chest add ~8 ~ ~
```

## 工具

挖掘时自动从整个背包（0-35 槽）选择对该方块最快的工具，耐久低于 1/4 的工具不再使用。
所有工具都低于 1/4 时会按箱子顺序补一把“适合该方块且耐久超过 1/4”的工具；
箱子也补不到时任务暂停并保留队列，换好工具按 `G` 继续。

## 运行参数

| 指令 | 说明 |
| --- | --- |
| `/automaton delay <0-40>` | 每个动作后的冷却 tick，默认 2 |
| `/automaton volume <1-262144>` | 选区体积上限，默认 32768 |

两条都会写回 `config/automaton.json`。

## 按键

| 按键 | 行为 |
| --- | --- |
| `G` | 暂停 / 继续 |
| `H` | 停止并清空队列 |

按键可以在原版“按键绑定”里改，分类为“自动傀儡 / Automaton”。

## 常见返回

| 提示 | 原因 |
| --- | --- |
| 请先用 pos1 和 pos2 选两个角点 | 选区不完整 |
| 选区 N 格，超过上限 | 用 `volume` 提高上限，或缩小选区 |
| 未知方块 | 方块 ID 拼写错误 |
| 目标超出触及范围 | 寻路也到不了，检查路线是否被水、岩浆或 3 格以上落差阻断 |
| 材料耗尽 | 背包里没有目标方块，且没有可用箱子补料 |
| 没有可用工具...已暂停 | 工具耐久都低于 1/4 且箱子补不到；换工具后按 G 继续 |
| 无法到达箱子 | 箱子被围住/不在可站立面附近，换一个箱子或清理通路 |
| 背包已满 | 清理背包，或减少一次要补的数量 |

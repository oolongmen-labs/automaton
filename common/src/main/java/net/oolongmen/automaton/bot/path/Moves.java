package net.oolongmen.automaton.bot.path;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * 邻居生成：把“人能做的动作”翻译成带代价的边。
 * <p>
 * 参考 Baritone 的 Movement 分层思路，但只保留纯客户端能可靠执行的部分：
 * 平走/斜走、上跳、下落、游泳、攀爬、挖穿、搭桥。所有动作最终都通过原版按键与
 * {@code MultiPlayerGameMode} 完成，不伪造移动包。
 */
final class Moves {
    private static final int[][] HORIZONTAL = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    static final class Edge {
        final BlockPos next;
        final List<BlockPos> toBreak;
        final BlockPos toPlace;
        final double cost;

        Edge(BlockPos next, List<BlockPos> toBreak, BlockPos toPlace, double cost) {
            this.next = next;
            this.toBreak = toBreak;
            this.toPlace = toPlace;
            this.cost = cost;
        }
    }

    private Moves() {
    }

    static List<Edge> expand(ClientLevel level, BlockPos pos, boolean canBreak, boolean canPlace,
                             BlockPos protectMin, BlockPos protectMax) {
        List<Edge> out = new ArrayList<>(8);

        for (int[] delta : HORIZONTAL) {
            int dx = delta[0];
            int dz = delta[1];
            boolean diagonal = dx != 0 && dz != 0;
            BlockPos next = pos.offset(dx, 0, dz);

            // 斜走不允许贴着墙角“切角”，否则会被方块卡住
            if (diagonal && (!emptyColumn(level, pos.offset(dx, 0, 0)) || !emptyColumn(level, pos.offset(0, 0, dz)))) {
                continue;
            }

            // 水里：允许横向游泳，也允许从水里爬上岸
            if (Walkability.isWater(level, pos) || Walkability.isWater(level, next)) {
                if (Walkability.isSwimmable(level, next)) {
                    out.add(new Edge(next, List.of(), null, diagonal ? 2.8 : 2.0));
                    continue;
                }
                if (Walkability.isFloor(level, next)) {
                    out.add(new Edge(next, List.of(), null, 2.4));
                    continue;
                }
            }

            if (Walkability.isFloor(level, next)) {
                out.add(new Edge(next, List.of(), null, diagonal ? 1.414 : 1.0));
                continue;
            }

            // 从地面走进梯子/藤蔓/脚手架
            if (Walkability.isClimbable(level, next) && Walkability.isSwimmable(level, next.above())) {
                out.add(new Edge(next, List.of(), null, 1.6));
                continue;
            }

            // 被方块挡住：尝试挖穿（脚下这一格 + 头这一格）
            if (!Walkability.isSwimmable(level, next) || !Walkability.isSwimmable(level, next.above())) {
                if (canBreak) {
                    Edge mine = mineThrough(level, next, protectMin, protectMax);
                    if (mine != null) {
                        out.add(mine);
                    }
                }
                continue;
            }

            // 空档：向下找最多 3 格落地
            boolean dropped = false;
            for (int depth = 1; depth <= 3; depth++) {
                BlockPos below = next.below(depth);
                if (!Walkability.isSwimmable(level, next.above(depth - 1)) && depth > 1) {
                    break;
                }
                if (Walkability.isFloor(level, below)) {
                    out.add(new Edge(below, List.of(), null, 0.8 + 0.3 * depth));
                    dropped = true;
                    break;
                }
            }
            if (dropped) {
                continue;
            }

            // 空档：搭桥（在 next 下方放一块，再走过去）
            if (canPlace && Walkability.isFloor(level, pos.below())
                    && Walkability.isSwimmable(level, next.below())
                    && allowed(protectMin, protectMax, next.below())) {
                out.add(new Edge(next, List.of(), next.below(), 4.5));
                continue;
            }

            // 往上跨 1 格：需要头顶空间
            if (Walkability.isFloor(level, next.above())
                    && Walkability.isSwimmable(level, pos.above(2))
                    && Walkability.isSwimmable(level, next.above(2))) {
                out.add(new Edge(next.above(), List.of(), null, 1.8));
            }
        }

        // 攀爬：梯子/藤蔓/脚手架向上
        if (Walkability.isClimbable(level, pos) || Walkability.isClimbable(level, pos.above())) {
            BlockPos up = pos.above();
            if (Walkability.isFloor(level, up) || Walkability.isClimbable(level, up)) {
                out.add(new Edge(up, List.of(), null, 1.3));
            }
        }
        // 水里上浮
        if (Walkability.isWater(level, pos) && Walkability.isSwimmable(level, pos.above())) {
            out.add(new Edge(pos.above(), List.of(), null, 1.2));
        }
        return out;
    }

    private static Edge mineThrough(ClientLevel level, BlockPos feet, BlockPos protectMin, BlockPos protectMax) {
        if (!Walkability.isFloor(level, feet.below())) {
            // 不做“向下挖穿地板”，避免把自己挖进岩浆或虚空
            return null;
        }
        List<BlockPos> toBreak = new ArrayList<>(2);
        double hardness = 0.0;
        for (BlockPos p : List.of(feet, feet.above())) {
            if (Walkability.isSwimmable(level, p)) {
                continue;
            }
            if (!allowed(protectMin, protectMax, p)) {
                return null;
            }
            BlockState state = level.getBlockState(p);
            if (state.getFluidState().isEmpty() && state.getCollisionShape(level, p).isEmpty()) {
                return null;
            }
            float speed = state.getDestroySpeed(level, p);
            if (speed < 0.0F) {
                return null;
            }
            hardness += Math.min(speed, 30.0F);
            toBreak.add(p);
        }
        if (toBreak.isEmpty()) {
            return null;
        }
        return new Edge(feet, toBreak, null, 3.0 + hardness * 0.25);
    }

    private static boolean emptyColumn(ClientLevel level, BlockPos pos) {
        return Walkability.isSwimmable(level, pos) && Walkability.isSwimmable(level, pos.above());
    }

    private static boolean allowed(BlockPos min, BlockPos max, BlockPos pos) {
        if (min == null || max == null) {
            return true;
        }
        return pos.getX() < min.getX() || pos.getX() > max.getX()
                || pos.getY() < min.getY() || pos.getY() > max.getY()
                || pos.getZ() < min.getZ() || pos.getZ() > max.getZ();
    }
}

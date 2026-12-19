package net.oolongmen.automaton.bot.path;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * 四向 A*，节点是“脚下地板方块”。
 * <p>
 * 允许的移动：平走、向上跨 1 格（需要跳跃）、向下落最多 3 格（不摔伤）。
 * 不破坏方块、不放置方块、不跨缺口、不穿过水和岩浆。
 */
public final class PathFinder {
    private static final int[][] HORIZONTAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final double EYE_HEIGHT = 1.62;

    /**
     * @param start       起点地板（可为玩家当前踩着的地板）
     * @param target      要操作的方块
     * @param reach       玩家交互距离
     * @param maxDistance 起点到任意节点的最大直线距离
     * @param maxNodes    最多展开多少节点
     * @return 地板节点序列（含起点），找不到返回 null
     */
    public List<BlockPos> find(ClientLevel level, BlockPos start, BlockPos target, double reach,
                               int maxDistance, int maxNodes) {
        if (start == null || target == null) {
            return null;
        }
        if (start.distSqr(target) > (double) maxDistance * maxDistance) {
            return null;
        }

        Map<BlockPos, Double> gScore = new HashMap<>();
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        Set<BlockPos> closed = new HashSet<>();
        PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(e -> e.f));

        gScore.put(start, 0.0);
        open.add(new Entry(start, heuristic(start, target)));

        while (!open.isEmpty()) {
            Entry entry = open.poll();
            BlockPos current = entry.pos;
            if (!closed.add(current)) {
                continue;
            }
            if (isGoal(level, current, target, reach)) {
                return reconstruct(cameFrom, current);
            }
            if (closed.size() > maxNodes) {
                return null;
            }

            double currentTop = Walkability.top(level, current);
            if (Double.isNaN(currentTop)) {
                continue;
            }
            double currentG = gScore.getOrDefault(current, Double.MAX_VALUE);

            for (int[] delta : HORIZONTAL) {
                BlockPos adjacent = current.offset(delta[0], 0, delta[1]);
                BlockPos next = null;
                double baseCost = 1.0;
                if (Walkability.isFloor(level, adjacent)) {
                    next = adjacent;
                } else if (Walkability.isPassable(level, adjacent)
                        && Walkability.isPassable(level, adjacent.above())
                        && Walkability.isFloor(level, adjacent.below())) {
                    // 门洞、开启的栅栏门、草丛这类“能穿过但没有地板”的格子：
                    // 允许一口气走到它后面那一格，但不允许借此跨过缺口（下方必须有地板）。
                    BlockPos beyond = adjacent.offset(delta[0], 0, delta[1]);
                    double doorwayTop = Walkability.top(level, adjacent.below());
                    if (Walkability.isFloor(level, beyond) && !Double.isNaN(doorwayTop)
                            && Math.abs(doorwayTop - currentTop) <= 1.0) {
                        next = beyond;
                        baseCost = 1.6;
                    }
                }
                if (next == null || next.distSqr(start) > (double) maxDistance * maxDistance) {
                    continue;
                }
                double nextTop = Walkability.top(level, next);
                double stepUp = nextTop - currentTop;
                // 上跨最多 1 格，下落最多 3 格；更大的落差会摔伤或根本跳不上去
                if (stepUp > 1.0 || stepUp < -3.0) {
                    continue;
                }
                double cost = baseCost;
                if (stepUp > 0.6) {
                    cost += 0.5;
                } else if (stepUp < -0.01) {
                    cost += 0.3;
                }
                double tentative = currentG + cost;
                if (tentative < gScore.getOrDefault(next, Double.MAX_VALUE)) {
                    gScore.put(next, tentative);
                    cameFrom.put(next, current);
                    open.add(new Entry(next, tentative + heuristic(next, target)));
                }
            }
        }
        return null;
    }

    /** 站在这个地板节点上时，眼睛到目标方块中心是否在交互距离内。 */
    private boolean isGoal(ClientLevel level, BlockPos node, BlockPos target, double reach) {
        double top = Walkability.top(level, node);
        if (Double.isNaN(top)) {
            return false;
        }
        Vec3 eye = new Vec3(node.getX() + 0.5, top + EYE_HEIGHT, node.getZ() + 0.5);
        double usable = Math.max(1.5, reach - 0.5);
        return eye.distanceToSqr(Vec3.atCenterOf(target)) <= usable * usable;
    }

    private double heuristic(BlockPos from, BlockPos to) {
        double dx = Math.abs(from.getX() - to.getX());
        double dz = Math.abs(from.getZ() - to.getZ());
        double dy = Math.abs(from.getY() - to.getY());
        return dx + dz + dy * 0.5;
    }

    private List<BlockPos> reconstruct(Map<BlockPos, BlockPos> cameFrom, BlockPos end) {
        List<BlockPos> path = new ArrayList<>();
        BlockPos cursor = end;
        while (cursor != null) {
            path.add(cursor);
            cursor = cameFrom.get(cursor);
        }
        Collections.reverse(path);
        return path;
    }

    private static final class Entry {
        private final BlockPos pos;
        private final double f;

        private Entry(BlockPos pos, double f) {
            this.pos = pos;
            this.f = f;
        }
    }
}

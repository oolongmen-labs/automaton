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
 * 可跨 tick 继续的 A* 搜索（Baritone 那种“算一会儿、动一会儿”的做法）。
 * <p>
 * 节点是“脚所在的地板格”，边由 {@link Moves} 生成：平走、斜走、上跳、下落、游泳、
 * 攀爬、挖穿、搭桥。每次 {@link #step(long)} 只在给定时间预算内展开节点，
 * 没算完就下一 tick 继续，不会把客户端卡住。
 */
public final class PathFinder {
    private static final double EYE_HEIGHT = 1.62;

    private ClientLevel level;
    private BlockPos start;
    private BlockPos target;
    private double reach;
    private int maxDistance;
    private int maxNodes;
    private boolean canBreak;
    private boolean canPlace;
    private BlockPos protectMin;
    private BlockPos protectMax;

    private Map<BlockPos, Double> gScore;
    private Map<BlockPos, NodeInfo> cameFrom;
    private Set<BlockPos> closed;
    private PriorityQueue<Entry> open;

    private List<PathStep> path;
    private boolean failed;
    private boolean done;

    public void begin(ClientLevel level, BlockPos start, BlockPos target, double reach,
                      int maxDistance, int maxNodes, boolean canBreak, boolean canPlace,
                      BlockPos protectMin, BlockPos protectMax) {
        this.level = level;
        this.start = start;
        this.target = target;
        this.reach = reach;
        this.maxDistance = maxDistance;
        this.maxNodes = maxNodes;
        this.canBreak = canBreak;
        this.canPlace = canPlace;
        this.protectMin = protectMin;
        this.protectMax = protectMax;

        this.gScore = new HashMap<>();
        this.cameFrom = new HashMap<>();
        this.closed = new HashSet<>();
        this.open = new PriorityQueue<>(Comparator.comparingDouble(e -> e.f));
        this.path = null;
        this.failed = false;
        this.done = false;

        if (start == null || target == null) {
            failed = true;
            done = true;
            return;
        }
        if (start.distSqr(target) > (double) maxDistance * maxDistance) {
            failed = true;
            done = true;
            return;
        }
        if (isGoal(start)) {
            path = List.of(new PathStep(start));
            done = true;
            return;
        }
        gScore.put(start, 0.0);
        open.add(new Entry(start, heuristic(start)));
    }

    public boolean finished() {
        return done;
    }

    public boolean failed() {
        return failed;
    }

    public List<PathStep> path() {
        return path;
    }

    /** 在 deadline（System.nanoTime）之前尽量多展开节点；返回是否已经结束。 */
    public boolean step(long deadlineNanos) {
        if (done) {
            return true;
        }
        while (!open.isEmpty()) {
            if (System.nanoTime() >= deadlineNanos) {
                return false;
            }
            Entry entry = open.poll();
            BlockPos current = entry.pos;
            if (!closed.add(current)) {
                continue;
            }
            if (isGoal(current)) {
                path = reconstruct(current);
                done = true;
                return true;
            }
            if (closed.size() > maxNodes) {
                failed = true;
                done = true;
                return true;
            }

            double currentG = gScore.getOrDefault(current, Double.MAX_VALUE);
            for (Moves.Edge edge : Moves.expand(level, current, canBreak, canPlace, protectMin, protectMax)) {
                BlockPos next = edge.next;
                if (next.distSqr(start) > (double) maxDistance * maxDistance) {
                    continue;
                }
                double tentative = currentG + edge.cost;
                if (tentative < gScore.getOrDefault(next, Double.MAX_VALUE)) {
                    gScore.put(next, tentative);
                    cameFrom.put(next, new NodeInfo(current, new PathStep(next, edge.toBreak, edge.toPlace)));
                    open.add(new Entry(next, tentative + heuristic(next)));
                }
            }
        }
        failed = true;
        done = true;
        return true;
    }

    /** 站在这个节点时，眼睛到目标方块中心是否在交互距离内。 */
    private boolean isGoal(BlockPos node) {
        double top = Walkability.top(level, node);
        if (Double.isNaN(top)) {
            top = node.getY();
        }
        Vec3 eye = new Vec3(node.getX() + 0.5, top + EYE_HEIGHT, node.getZ() + 0.5);
        double usable = Math.max(1.5, reach - 0.5);
        return eye.distanceToSqr(Vec3.atCenterOf(target)) <= usable * usable;
    }

    private double heuristic(BlockPos from) {
        double dx = Math.abs(from.getX() - target.getX());
        double dz = Math.abs(from.getZ() - target.getZ());
        double dy = Math.abs(from.getY() - target.getY());
        return Math.max(dx, dz) + Math.min(dx, dz) * 0.414 + dy * 0.5;
    }

    private List<PathStep> reconstruct(BlockPos end) {
        List<PathStep> steps = new ArrayList<>();
        BlockPos cursor = end;
        while (cursor != null) {
            NodeInfo info = cameFrom.get(cursor);
            if (info == null) {
                steps.add(new PathStep(cursor));
                break;
            }
            steps.add(info.step);
            cursor = info.parent;
        }
        Collections.reverse(steps);
        return steps;
    }

    private static final class NodeInfo {
        private final BlockPos parent;
        private final PathStep step;

        private NodeInfo(BlockPos parent, PathStep step) {
            this.parent = parent;
            this.step = step;
        }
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

package net.oolongmen.automaton.task.impl;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.bot.RestockStatus;
import net.oolongmen.automaton.bot.WalkStatus;
import net.oolongmen.automaton.task.Task;
import net.oolongmen.automaton.task.TaskContext;
import net.oolongmen.automaton.task.TaskStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 朝一个方向重复搭建。
 * 把“每一步的截面”展开成一条目标序列，然后逐个放置：
 * 墙 = 每步一列竖排；地面 = 每步一格；柱子 = 每步一格（方向通常朝上）。
 */
public final class BuildRepeatTask implements Task {
    public enum Pattern {
        /** 沿方向延伸、每次放 height 格高的竖墙。 */
        WALL,
        /** 沿方向铺一条单格宽的地面。 */
        FLOOR,
        /** 沿方向逐格延伸的柱子，方向一般选 up。 */
        PILLAR;

        public static Pattern parse(String input) {
            return switch (input.toLowerCase(Locale.ROOT)) {
                case "wall" -> WALL;
                case "floor" -> FLOOR;
                case "pillar" -> PILLAR;
                default -> null;
            };
        }
    }

    private final BlockPos anchor;
    private final Direction direction;
    private final int steps;
    private final int height;
    private final Pattern pattern;
    private final Block block;
    private final List<BlockPos> targets = new ArrayList<>();

    private int index;
    private int placed;
    private int skipped;
    private int failures;
    private int cooldown;

    public BuildRepeatTask(BlockPos anchor, Direction direction, int steps, int height, Pattern pattern, Block block) {
        this.anchor = anchor;
        this.direction = direction;
        this.steps = steps;
        this.height = height;
        this.pattern = pattern;
        this.block = block;
    }

    @Override
    public String name() {
        return "重复搭建（" + pattern.name().toLowerCase(Locale.ROOT) + "）";
    }

    @Override
    public void onStart(TaskContext context) {
        for (int step = 0; step < steps; step++) {
            BlockPos base = anchor.relative(direction, step);
            if (pattern == Pattern.WALL) {
                for (int y = 0; y < height; y++) {
                    targets.add(base.above(y));
                }
            } else {
                targets.add(base);
            }
            if (targets.size() >= context.config().maxSelectionVolume) {
                break;
            }
        }
        if (!context.actions().hasMaterial(block)) {
            context.actions().message(context.config().chestPositions().isEmpty()
                    ? "背包里没有建筑材料"
                    : "背包里没有建筑材料，材料不足时会去箱子补充");
        }
        if (!targets.isEmpty()) {
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (BlockPos target : targets) {
                minX = Math.min(minX, target.getX());
                minY = Math.min(minY, target.getY());
                minZ = Math.min(minZ, target.getZ());
                maxX = Math.max(maxX, target.getX());
                maxY = Math.max(maxY, target.getY());
                maxZ = Math.max(maxZ, target.getZ());
            }
            context.actions().setPathProtection(new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ));
        }
        context.actions().message("计划放置 " + targets.size() + " 格");
    }

    @Override
    public TaskStatus tick(TaskContext context) {
        if (cooldown > 0) {
            cooldown--;
            return TaskStatus.RUNNING;
        }

        while (index < targets.size()) {
            BlockPos pos = targets.get(index);
            if (context.actions().stateAt(pos).getBlock() == block) {
                index++;
                continue;
            }
            if (!context.actions().isReplaceable(pos)) {
                skipped++;
                index++;
                continue;
            }
            if (!context.actions().hasMaterial(block)) {
                RestockStatus restock = context.actions().restock(block, Math.max(1, targets.size() - index));
                if (restock == RestockStatus.BUSY) {
                    return TaskStatus.RUNNING;
                }
                if (restock != RestockStatus.READY) {
                    context.actions().message("材料耗尽，任务中止");
                    return TaskStatus.FAILED;
                }
            }
            if (!context.actions().canReach(pos)) {
                WalkStatus walk = context.actions().walkTo(pos);
                if (walk == WalkStatus.MOVING) {
                    return TaskStatus.RUNNING;
                }
                if (walk != WalkStatus.ARRIVED) {
                    context.actions().message("寻路无法到达 " + pos.toShortString() + "，已暂停；处理路线后按 G 继续");
                    return TaskStatus.PAUSED;
                }
            }

            Vec3 center = Vec3.atCenterOf(pos);
            if (!context.actions().lookAligned(center, context.config().lookToleranceDegrees)) {
                context.actions().lookAt(center);
                return TaskStatus.RUNNING;
            }

            boolean accepted = context.actions().placeBlock(pos, block);
            if (accepted) {
                placed++;
                index++;
                failures = 0;
            } else {
                failures++;
                if (failures > context.config().maxBlockRetries) {
                    context.actions().message("放置失败于 " + pos.toShortString() + "，任务中止");
                    return TaskStatus.FAILED;
                }
            }
            cooldown = context.config().actionDelayTicks;
            return TaskStatus.RUNNING;
        }
        return TaskStatus.DONE;
    }

    @Override
    public void onStop(TaskContext context, boolean completed) {
        context.actions().setPathProtection(null, null);
        context.actions().message("搭建结束：放置 " + placed + " 格，跳过 " + skipped + " 格");
    }

    @Override
    public String progress() {
        return placed + "/" + targets.size();
    }
}

package net.oolongmen.automaton.task.impl;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.bot.RestockStatus;
import net.oolongmen.automaton.bot.WalkStatus;
import net.oolongmen.automaton.selection.BlockSelection;
import net.oolongmen.automaton.task.Task;
import net.oolongmen.automaton.task.TaskContext;
import net.oolongmen.automaton.task.TaskStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * 用同一种方块填满选区，自下而上逐层放置。
 * 已经是目标方块的格子直接跳过，可重复执行（断点续建）。
 */
public final class FillAreaTask implements Task {
    private final BlockSelection selection;
    private final Block block;
    private final List<BlockPos> targets = new ArrayList<>();

    private int index;
    private int placed;
    private int skipped;
    private int failures;
    private int cooldown;

    public FillAreaTask(BlockSelection selection, Block block) {
        this.selection = selection;
        this.block = block;
    }

    @Override
    public String name() {
        return "填充选区";
    }

    @Override
    public void onStart(TaskContext context) {
        int limit = context.config().maxSelectionVolume;
        targets.addAll(selection.snapshot(BlockSelection.Order.BOTTOM_UP, context.actions().playerPos(), limit));
        if (selection.isComplete()) {
            context.actions().setPathProtection(selection.min(), selection.max());
        }
        if (selection.volume() > limit) {
            context.actions().message("选区超过上限，只处理前 " + limit + " 格");
        }
        if (!context.actions().hasMaterial(block)) {
            context.actions().message("背包里没有目标方块" + (context.config().chestPositions().isEmpty()
                    ? "，任务会失败" : "，材料不足时会去箱子补充"));
        }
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
        context.actions().message("填充结束：放置 " + placed + " 格，跳过 " + skipped + " 格");
    }

    @Override
    public String progress() {
        return placed + "/" + targets.size();
    }
}

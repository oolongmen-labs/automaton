package net.oolongmen.automaton.task.impl;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.bot.RestockStatus;
import net.oolongmen.automaton.bot.WalkStatus;
import net.oolongmen.automaton.selection.BlockSelection;
import net.oolongmen.automaton.task.Task;
import net.oolongmen.automaton.task.TaskContext;
import net.oolongmen.automaton.task.TaskStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 挖掘选区：按由近到远排序，逐个推进破坏进度。
 * 一次只处理一个方块，破坏完成后再取下一个，避免“多点同时开挖”被服务端拒绝。
 */
public final class MineAreaTask implements Task {
    private final BlockSelection selection;
    private final Predicate<BlockState> filter;
    private final List<BlockPos> targets = new ArrayList<>();

    private int index;
    private int mined;
    private int skipped;
    private int failures;
    private int cooldown;
    private int lastStage;
    private BlockPos lastAttempt;
    /** 已经决定“没有工具可用，改为空手”的记录，避免每格都去箱子重试。 */
    private boolean handMode;
    private boolean handFallbackNotified;

    public MineAreaTask(BlockSelection selection, Predicate<BlockState> filter) {
        this.selection = selection;
        this.filter = filter;
    }

    @Override
    public String name() {
        return "挖掘选区";
    }

    @Override
    public void onStart(TaskContext context) {
        int limit = context.config().maxSelectionVolume;
        List<BlockPos> candidates = selection.snapshot(BlockSelection.Order.NEAREST, context.actions().playerPos(), limit);
        for (BlockPos pos : candidates) {
            if (filter.test(context.actions().stateAt(pos))) {
                targets.add(pos);
            }
        }
        if (selection.volume() > limit) {
            context.actions().message("选区超过上限，只处理前 " + limit + " 格");
        }
        if (selection.isComplete()) {
            context.actions().setPathProtection(selection.min(), selection.max());
        }
        context.actions().message("待挖掘方块: " + targets.size());
    }

    @Override
    public TaskStatus tick(TaskContext context) {
        if (cooldown > 0) {
            cooldown--;
            return TaskStatus.RUNNING;
        }

        while (index < targets.size()) {
            BlockPos pos = targets.get(index);
            if (context.actions().isAir(pos)) {
                index++;
                failures = 0;
                continue;
            }
            if (!context.actions().isBreakable(pos)) {
                if (context.actions().isUnbreakable(pos)) {
                    String name = context.actions().stateAt(pos).getBlock().getName().getString();
                    context.actions().message("跳过不可挖掘方块 " + name + " (" + format(pos) + ")");
                }
                skipped++;
                index++;
                continue;
            }
            if (!context.actions().canReach(pos)) {
                lastAttempt = null;
                failures = 0;
                WalkStatus walk = context.actions().walkTo(pos);
                if (walk == WalkStatus.MOVING) {
                    return TaskStatus.RUNNING;
                }
                if (walk != WalkStatus.ARRIVED) {
                    context.actions().message("寻路无法到达 " + format(pos) + "，已暂停；处理路线后按 G 继续");
                    return TaskStatus.PAUSED;
                }
            }

            boolean usableTool = context.actions().hasUsableTool(pos);
            if (usableTool) {
                handMode = false;
                handFallbackNotified = false;
            }
            if (context.config().autoTool && !context.actions().creative() && !usableTool) {
                boolean handOk = context.actions().canMineByHand(pos);
                if (!handMode || !handOk) {
                    // 背包没工具：先去箱子补；补不到再决定空手还是暂停
                    RestockStatus restock = context.actions().restockTool(pos);
                    if (restock == RestockStatus.BUSY) {
                        return TaskStatus.RUNNING;
                    }
                    if (restock == RestockStatus.READY) {
                        handMode = false;
                    } else if (handOk) {
                        handMode = true;
                        if (!handFallbackNotified) {
                            handFallbackNotified = true;
                            context.actions().message("背包与箱子都没有可用工具，改为空手挖掘");
                        }
                    } else {
                        context.actions().message("没有可用工具，且箱子无法补充，已暂停；补充工具后按 G 继续");
                        return TaskStatus.PAUSED;
                    }
                } else if (!handFallbackNotified) {
                    handFallbackNotified = true;
                    context.actions().message("背包与箱子都没有可用工具，改为空手挖掘");
                }
            }

            Vec3 center = Vec3.atCenterOf(pos);
            if (!context.actions().lookAligned(center, context.config().lookToleranceDegrees)) {
                context.actions().lookAt(center);
                return TaskStatus.RUNNING;
            }

            boolean gone = context.actions().breakBlockTick(pos);
            if (gone) {
                mined++;
                index++;
                failures = 0;
                lastAttempt = null;
            } else {
                int stage = context.actions().breakProgress();
                if (!pos.equals(lastAttempt) || stage != lastStage) {
                    // 换了目标，或破坏进度在推进：都不算失败
                    lastAttempt = pos;
                    lastStage = stage;
                    failures = 0;
                } else {
                    failures++;
                }
                if (failures > context.config().maxBlockRetries) {
                    context.actions().message("无法破坏 " + format(pos) + "，任务中止");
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
        context.actions().message("挖掘结束：完成 " + mined + " 格，跳过 " + skipped + " 格");
    }

    @Override
    public String progress() {
        return mined + "/" + targets.size();
    }

    private static String format(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}

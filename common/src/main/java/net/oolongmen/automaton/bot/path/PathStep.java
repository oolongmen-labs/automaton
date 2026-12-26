package net.oolongmen.automaton.bot.path;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * 路线上的一个节点：走到 {@link #pos} 之前，可能需要先挖掉 {@link #toBreak}，
 * 或在 {@link #toPlace} 放一个方块搭桥。
 * <p>
 * 与 Baritone 的 Movement 类似，但这里刻意做薄：动作只在执行层按节点处理，
 * 搜索层只负责“这个节点能不能进、进去要付多少代价”。
 */
public final class PathStep {
    public final BlockPos pos;
    public final List<BlockPos> toBreak;
    public final BlockPos toPlace;

    public PathStep(BlockPos pos) {
        this(pos, List.of(), null);
    }

    public PathStep(BlockPos pos, List<BlockPos> toBreak, BlockPos toPlace) {
        this.pos = pos;
        this.toBreak = List.copyOf(toBreak);
        this.toPlace = toPlace;
    }
}

package net.oolongmen.automaton.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 任务与游戏世界之间的唯一接口。
 * 所有 Minecraft API 调用都收敛在实现类里，任务层只关心“能不能做、做成了没有”。
 */
public interface PlayerActions {
    /** 玩家眼睛/身体所在位置，用于排序目标。 */
    Vec3 playerPos();

    boolean canReach(BlockPos pos);

    boolean isAir(BlockPos pos);

    /** 草、雪、水等可以被直接替换的方块。 */
    boolean isReplaceable(BlockPos pos);

    BlockState stateAt(BlockPos pos);

    /** 把视线转向目标点（可平滑）。 */
    void lookAt(Vec3 target);

    boolean lookAligned(Vec3 target, double toleranceDegrees);

    /** 对目标方块推进一次挖掘，返回该方块是否已经消失。 */
    boolean breakBlockTick(BlockPos pos);

    /** 当前挖掘进度阶段（0-9），用于区分“敲不动”和“正在敲”。 */
    int breakProgress();

    /** 是否可以挖：排除流体与不可破坏方块。 */
    boolean isBreakable(BlockPos pos);

    /** 尝试放置一个方块，返回这次交互是否被客户端接受。 */
    boolean placeBlock(BlockPos pos, Block block);

    /** 把指定方块换到主手，返回是否成功。 */
    boolean ensureHeld(Block block);

    boolean hasMaterial(Block block);

    boolean creative();

    void message(String text);

    void overlay(String text);
}

package net.oolongmen.automaton.bot.path;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Set;

/**
 * “能不能站、能不能过”的判定。
 * <p>
 * 站面按碰撞箱上表面判断，因此自动覆盖：完整方块、楼梯、台阶、栅栏、闭合的栅栏门、
 * 闭合的活板门、地毯、雪层等所有可以踩的方块；只显式排除大型垂滴叶和会持续伤害玩家的方块。
 */
public final class Walkability {
    /** 站上去会掉血/减速的方块，寻路时主动避开。 */
    private static final Set<Block> DAMAGING = Set.of(
            Blocks.MAGMA_BLOCK,
            Blocks.CACTUS,
            Blocks.CAMPFIRE,
            Blocks.SOUL_CAMPFIRE,
            Blocks.POWDER_SNOW,
            Blocks.SWEET_BERRY_BUSH,
            Blocks.WITHER_ROSE);

    private Walkability() {
    }

    /** 玩家身体能否占据这一格：无碰撞箱、无流体。 */
    public static boolean isPassable(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.getCollisionShape(level, pos).isEmpty();
    }

    /** 这一格是不是水（含流动水）。岩浆不算，仍然当危险区域排除。 */
    public static boolean isWater(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        return level.getBlockState(pos).getFluidState().getType() == Fluids.WATER;
    }

    /** 玩家身体能否占据这一格：允许水，但不能有碰撞箱或岩浆。 */
    public static boolean isSwimmable(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.getFluidState().isEmpty() && !isWater(level, pos)) {
            return false;
        }
        return state.getCollisionShape(level, pos).isEmpty();
    }

    /** 梯子、藤蔓、脚手架等可以攀爬的方块。 */
    public static boolean isClimbable(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        return level.getBlockState(pos).is(BlockTags.CLIMBABLE);
    }

    /** 有碰撞箱（可以当支撑面/墙）。 */
    public static boolean hasCollision(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** 方块碰撞箱上表面的世界坐标 Y；没有碰撞箱时返回 NaN。 */
    public static double top(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return Double.NaN;
        }
        return pos.getY() + shape.max(Direction.Axis.Y);
    }

    /**
     * 这一格能否作为“脚下地板”。
     * 上表面必须存在且不高于 1.5 格（栅栏/墙顶），脚上方两格必须能容纳玩家。
     */
    public static boolean isFloor(ClientLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty() || isExcluded(state)) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return false;
        }
        double height = shape.max(Direction.Axis.Y);
        if (height <= 0.05 || height > 1.5) {
            return false;
        }
        return isPassable(level, pos.above()) && isPassable(level, pos.above(2));
    }

    /** 大型垂滴叶不稳定，踩上去会把人弹下去；打开的活板门只剩薄边，都不当路。 */
    public static boolean isExcluded(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.BIG_DRIPLEAF || block == Blocks.BIG_DRIPLEAF_STEM) {
            return true;
        }
        if (block instanceof TrapDoorBlock && state.getValue(TrapDoorBlock.OPEN)) {
            return true;
        }
        return DAMAGING.contains(block);
    }

    /** 从玩家脚所在格向下找 3 格，返回真正踩着的地板方块。 */
    public static BlockPos floorUnder(ClientLevel level, BlockPos feet) {
        for (int dy = 0; dy >= -3; dy--) {
            BlockPos candidate = feet.offset(0, dy, 0);
            if (isFloor(level, candidate)) {
                return candidate;
            }
        }
        return null;
    }
}

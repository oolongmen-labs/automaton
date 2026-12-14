package net.oolongmen.automaton.selection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 由两个角点定义的立方体选区。
 * 只存坐标，不碰世界，方便在指令、任务之间传递。
 */
public final class BlockSelection {
    public enum Order {
        /** 由近到远，适合挖掘。 */
        NEAREST,
        /** 自下而上逐层，适合填充/搭建。 */
        BOTTOM_UP,
        /** 自上而下，适合拆楼。 */
        TOP_DOWN
    }

    private BlockPos first;
    private BlockPos second;

    public boolean isComplete() {
        return first != null && second != null;
    }

    public BlockPos first() {
        return first;
    }

    public BlockPos second() {
        return second;
    }

    public void setFirst(BlockPos pos) {
        this.first = pos;
    }

    public void setSecond(BlockPos pos) {
        this.second = pos;
    }

    public void clear() {
        first = null;
        second = null;
    }

    public BlockPos min() {
        return new BlockPos(
                Math.min(first.getX(), second.getX()),
                Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()));
    }

    public BlockPos max() {
        return new BlockPos(
                Math.max(first.getX(), second.getX()),
                Math.max(first.getY(), second.getY()),
                Math.max(first.getZ(), second.getZ()));
    }

    public long volume() {
        if (!isComplete()) {
            return 0;
        }
        BlockPos min = min();
        BlockPos max = max();
        return (long) (max.getX() - min.getX() + 1)
                * (max.getY() - min.getY() + 1)
                * (max.getZ() - min.getZ() + 1);
    }

    /**
     * 拍一份坐标快照。超过 limit 时截断，调用方应先检查 {@link #volume()}。
     */
    public List<BlockPos> snapshot(Order order, Vec3 origin, int limit) {
        List<BlockPos> result = new ArrayList<>();
        if (!isComplete()) {
            return result;
        }
        BlockPos min = min();
        BlockPos max = max();

        if (order == Order.TOP_DOWN) {
            for (int y = max.getY(); y >= min.getY(); y--) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    for (int x = min.getX(); x <= max.getX(); x++) {
                        result.add(new BlockPos(x, y, z));
                        if (result.size() >= limit) {
                            return result;
                        }
                    }
                }
            }
        } else {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    for (int x = min.getX(); x <= max.getX(); x++) {
                        result.add(new BlockPos(x, y, z));
                        if (result.size() >= limit) {
                            break;
                        }
                    }
                    if (result.size() >= limit) {
                        break;
                    }
                }
                if (result.size() >= limit) {
                    break;
                }
            }
        }

        if (order == Order.NEAREST && origin != null) {
            result.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(origin)));
        }
        return result;
    }
}

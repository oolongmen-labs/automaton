package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.bot.path.PathFinder;
import net.oolongmen.automaton.bot.path.Walkability;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.util.MathUtil;

import java.util.List;

/**
 * 沿 A* 路线行走：只用原版按键（前进/跳跃），不修改速度、不传送。
 * 每次 tick 推进一步，任务层看到 MOVING 就下一 tick 继续调用。
 */
public final class WalkController {
    private final Minecraft client;
    private final AutomatonConfig config;
    private final PathFinder pathFinder = new PathFinder();

    private BlockPos goal;
    private List<BlockPos> path;
    private int index;
    private boolean replanned;
    private int stuckTicks;
    private Vec3 lastPos;
    private int jumpTicks;
    private boolean active;

    public WalkController(Minecraft client, AutomatonConfig config) {
        this.client = client;
        this.config = config;
    }

    public boolean isWalking() {
        return active;
    }

    public WalkStatus tick(BlockPos target) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) {
            stop();
            return WalkStatus.STUCK;
        }
        if (reachable(player, target)) {
            stop();
            return WalkStatus.ARRIVED;
        }
        if (!active || !target.equals(goal)) {
            reset(target);
        }
        if (!config.autoWalk) {
            stop();
            return WalkStatus.NO_PATH;
        }

        if (path == null) {
            BlockPos start = Walkability.floorUnder(level, player.blockPosition());
            path = pathFinder.find(level, start, target, player.blockInteractionRange(),
                    config.maxPathDistance, config.maxPathNodes);
            index = 0;
            if (path == null || path.isEmpty()) {
                stop();
                return WalkStatus.NO_PATH;
            }
            lastPos = player.position();
            stuckTicks = 0;
        }

        // 跳过已经站上去的节点
        while (index < path.size()) {
            BlockPos node = path.get(index);
            double top = Walkability.top(level, node);
            double horizontal = Math.hypot(player.getX() - (node.getX() + 0.5), player.getZ() - (node.getZ() + 0.5));
            if (horizontal <= 0.55 && player.getY() >= top - 0.35 && player.getY() <= top + 1.15) {
                index++;
            } else {
                break;
            }
        }
        if (index >= path.size()) {
            stop();
            return reachable(player, target) ? WalkStatus.ARRIVED : WalkStatus.STUCK;
        }

        BlockPos next = path.get(index);
        double nextTop = Walkability.top(level, next);
        if (Double.isNaN(nextTop)) {
            // 地形变了（楼梯被挖掉等），重新算一次
            if (!replanned) {
                replanned = true;
                path = null;
                return WalkStatus.MOVING;
            }
            stop();
            return WalkStatus.NO_PATH;
        }

        // 只转水平朝向，俯仰角留空，避免走路时盯着天或地
        double dx = (next.getX() + 0.5) - player.getX();
        double dz = (next.getZ() + 0.5) - player.getZ();
        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
        float yaw = config.smoothLooking
                ? player.getYRot() + MathUtil.clamp(MathUtil.wrapDegrees(targetYaw - player.getYRot()), -30.0F, 30.0F)
                : targetYaw;
        player.setYRot(yaw);
        player.setYHeadRot(yaw);

        client.options.keyUp.setDown(true);
        client.options.keySprint.setDown(false);

        double horizontal = Math.hypot(dx, dz);
        boolean needJump = nextTop > player.getY() + 0.35;
        if (needJump && horizontal < 2.2) {
            client.options.keyJump.setDown(true);
            jumpTicks = 8;
        } else if (jumpTicks > 0) {
            jumpTicks--;
        } else {
            client.options.keyJump.setDown(false);
        }

        // 卡住检测：连续 3 秒几乎没有位移，先重算一次，再不行判定 STUCK
        if (lastPos == null) {
            lastPos = player.position();
        }
        if (player.position().distanceToSqr(lastPos) > 0.16) {
            lastPos = player.position();
            stuckTicks = 0;
        } else if (++stuckTicks > 60) {
            if (!replanned) {
                replanned = true;
                path = null;
                stuckTicks = 0;
                return WalkStatus.MOVING;
            }
            stop();
            return WalkStatus.STUCK;
        }
        return WalkStatus.MOVING;
    }

    /** 暂停时松开按键，但保留路线，恢复后继续。 */
    public void pauseMovement() {
        if (client.options != null) {
            client.options.keyUp.setDown(false);
            client.options.keyJump.setDown(false);
            client.options.keySprint.setDown(false);
        }
    }

    public void stop() {
        pauseMovement();
        active = false;
        path = null;
        index = 0;
        goal = null;
        replanned = false;
        stuckTicks = 0;
        lastPos = null;
        jumpTicks = 0;
    }

    private void reset(BlockPos target) {
        stop();
        goal = target;
        active = true;
    }

    private boolean reachable(LocalPlayer player, BlockPos pos) {
        double range = player.blockInteractionRange();
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= range * range;
    }
}

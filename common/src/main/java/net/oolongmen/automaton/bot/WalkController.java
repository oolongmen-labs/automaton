package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.bot.path.PathFinder;
import net.oolongmen.automaton.bot.path.PathStep;
import net.oolongmen.automaton.bot.path.Walkability;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.util.MathUtil;

import java.util.List;

/**
 * 沿路线行走：搜索由 {@link PathFinder} 跨 tick 推进，执行只用原版按键与
 * {@code MultiPlayerGameMode}，不伪造移动包、不修改速度。
 * <p>
 * 与 Baritone 一样把“算路”和“走路”分开：算路每 tick 有固定时间预算，
 * 走路按节点逐个执行，遇到挖穿/搭桥节点先完成动作再前进。
 */
public final class WalkController {
    /** 每 tick 最多花多少纳秒算路，避免大范围搜索卡帧。 */
    private static final long SEARCH_BUDGET_NANOS = 6_000_000L;
    /** 单个挖穿/放置节点最多等多少 tick。 */
    private static final int ACTION_TIMEOUT_TICKS = 200;

    private final Minecraft client;
    private final AutomatonConfig config;
    private final PlayerActions actions;
    private final PathFinder finder = new PathFinder();

    private BlockPos goal;
    private List<PathStep> path;
    private int index;
    private boolean searching;
    private boolean replanned;
    private int stuckTicks;
    private Vec3 lastPos;
    private int jumpTicks;
    private int actionTicks;
    private boolean active;
    private boolean actionFailed;

    private BlockPos protectMin;
    private BlockPos protectMax;
    /** 是否允许寻路挖穿/搭桥；去箱子补料的路上关掉，避免顺手拆家。 */
    private boolean allowEdit = true;

    public WalkController(Minecraft client, AutomatonConfig config, PlayerActions actions) {
        this.client = client;
        this.config = config;
        this.actions = actions;
    }

    public boolean isWalking() {
        return active;
    }

    /** 临时关闭/恢复寻路的挖穿与搭桥。 */
    public void setEditing(boolean editing) {
        this.allowEdit = editing;
    }

    /** 设置寻路禁止破坏/放置的区域（含端点）；传 null 清除。 */
    public void setProtection(BlockPos min, BlockPos max) {
        this.protectMin = min;
        this.protectMax = max;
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
            if (!searching) {
                BlockPos start = Walkability.isWater(level, player.blockPosition())
                        ? player.blockPosition()
                        : Walkability.floorUnder(level, player.blockPosition());
                if (start == null) {
                    stop();
                    return WalkStatus.NO_PATH;
                }
                finder.begin(level, start, target, player.blockInteractionRange(),
                        config.maxPathDistance, config.maxPathNodes,
                        allowEdit, allowEdit && actions.hasPlaceMaterial(), protectMin, protectMax);
                searching = true;
                actionFailed = false;
            }
            finder.step(System.nanoTime() + SEARCH_BUDGET_NANOS);
            if (!finder.finished()) {
                pauseMovement();
                return WalkStatus.MOVING;
            }
            searching = false;
            if (finder.failed() || finder.path() == null || finder.path().isEmpty()) {
                stop();
                return WalkStatus.NO_PATH;
            }
            path = finder.path();
            index = 0;
            lastPos = player.position();
            stuckTicks = 0;
            actionTicks = 0;
        }

        // 跳过已经站上去的节点
        while (index < path.size()) {
            PathStep step = path.get(index);
            if (step.toBreak.isEmpty() && step.toPlace == null && arrivedAt(player, level, step.pos)) {
                index++;
            } else {
                break;
            }
        }
        if (index >= path.size()) {
            stop();
            return reachable(player, target) ? WalkStatus.ARRIVED : WalkStatus.STUCK;
        }

        PathStep step = path.get(index);

        // 1) 先挖穿挡路的方块
        for (BlockPos block : step.toBreak) {
            if (level.getBlockState(block).isAir()) {
                continue;
            }
            actions.lookAt(Vec3.atCenterOf(block));
            pauseKeys();
            actions.breakForPath(block);
            if (++actionTicks > ACTION_TIMEOUT_TICKS) {
                return replanOrGiveUp();
            }
            return WalkStatus.MOVING;
        }
        actionTicks = 0;

        // 2) 再搭桥
        if (step.toPlace != null && !Walkability.hasCollision(level, step.toPlace)) {
            actions.lookAt(Vec3.atCenterOf(step.toPlace));
            pauseKeys();
            if (!actions.placeForPath(step.toPlace) && ++actionTicks > ACTION_TIMEOUT_TICKS) {
                return replanOrGiveUp();
            }
            return WalkStatus.MOVING;
        }
        actionTicks = 0;

        // 3) 普通移动：转向 + 前进，需要时跳跃/上浮/攀爬
        double nextTop = nodeY(level, step.pos);
        if (Double.isNaN(nextTop)) {
            return replanOrGiveUp();
        }

        double dx = (step.pos.getX() + 0.5) - player.getX();
        double dz = (step.pos.getZ() + 0.5) - player.getZ();
        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
        float yaw = config.smoothLooking
                ? player.getYRot() + MathUtil.clamp(MathUtil.wrapDegrees(targetYaw - player.getYRot()), -30.0F, 30.0F)
                : targetYaw;
        player.setYRot(yaw);
        player.setYHeadRot(yaw);

        client.options.keyUp.setDown(true);
        client.options.keySprint.setDown(false);

        double horizontal = Math.hypot(dx, dz);
        boolean inWater = Walkability.isWater(level, player.blockPosition())
                || Walkability.isWater(level, player.blockPosition().above());
        boolean climbing = Walkability.isClimbable(level, player.blockPosition())
                || Walkability.isClimbable(level, player.blockPosition().above());
        boolean needJump = nextTop > player.getY() + 0.35 || (inWater && nextTop > player.getY() + 0.1);
        if (climbing && horizontal < 1.2) {
            client.options.keyJump.setDown(true);
            jumpTicks = 8;
        } else if (needJump && horizontal < 2.2) {
            client.options.keyJump.setDown(true);
            jumpTicks = 8;
        } else if (jumpTicks > 0) {
            jumpTicks--;
        } else {
            client.options.keyJump.setDown(false);
        }

        // 到节点了就前进
        if (arrivedAt(player, level, step.pos)) {
            index++;
            actionTicks = 0;
            lastPos = player.position();
            stuckTicks = 0;
            return WalkStatus.MOVING;
        }

        // 卡住检测：连续 3 秒几乎没有位移，先重算一次，再不行判定失败
        if (lastPos == null) {
            lastPos = player.position();
        }
        if (player.position().distanceToSqr(lastPos) > 0.16) {
            lastPos = player.position();
            stuckTicks = 0;
        } else if (++stuckTicks > 60) {
            return replanOrGiveUp();
        }
        return WalkStatus.MOVING;
    }

    private WalkStatus replanOrGiveUp() {
        pauseMovement();
        if (!replanned) {
            replanned = true;
            path = null;
            searching = false;
            stuckTicks = 0;
            actionTicks = 0;
            return WalkStatus.MOVING;
        }
        stop();
        return WalkStatus.NO_PATH;
    }

    /** 暂停时松开按键，但保留路线，恢复后继续。 */
    public void pauseMovement() {
        if (client.options != null) {
            pauseKeys();
        }
    }

    private void pauseKeys() {
        client.options.keyUp.setDown(false);
        client.options.keyJump.setDown(false);
        client.options.keySprint.setDown(false);
    }

    public void stop() {
        pauseMovement();
        active = false;
        path = null;
        index = 0;
        goal = null;
        searching = false;
        replanned = false;
        stuckTicks = 0;
        lastPos = null;
        jumpTicks = 0;
        actionTicks = 0;
        actionFailed = false;
        allowEdit = true;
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

    /** 站在节点上（或已经非常接近），不要求精确坐标。 */
    /** 节点的“脚底高度”：地板取上表面，水里/梯子/挖穿后的空气格取该格底部。 */
    private static double nodeY(ClientLevel level, BlockPos node) {
        double top = Walkability.top(level, node);
        return Double.isNaN(top) ? node.getY() : top;
    }

    private boolean arrivedAt(LocalPlayer player, ClientLevel level, BlockPos node) {
        double top = nodeY(level, node);
        if (Double.isNaN(top)) {
            return false;
        }
        double horizontal = Math.hypot(player.getX() - (node.getX() + 0.5), player.getZ() - (node.getZ() + 0.5));
        return horizontal <= 0.6 && player.getY() >= top - 0.4 && player.getY() <= top + 1.1;
    }
}

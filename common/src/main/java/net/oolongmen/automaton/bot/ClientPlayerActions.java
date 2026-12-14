package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.util.MathUtil;

/**
 * 真实客户端动作实现：直接走原版交互链路（MultiPlayerGameMode + 视线），
 * 不伪造数据包，服务端看到的和玩家手动操作是同一条路径。
 */
public final class ClientPlayerActions implements PlayerActions {
    private final Minecraft client;
    private final AutomatonConfig config;
    private BlockPos breaking;

    public ClientPlayerActions(Minecraft client, AutomatonConfig config) {
        this.client = client;
        this.config = config;
    }

    @Override
    public Vec3 playerPos() {
        LocalPlayer player = client.player;
        return player == null ? Vec3.ZERO : player.getEyePosition();
    }

    @Override
    public boolean canReach(BlockPos pos) {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        double range = player.blockInteractionRange();
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= range * range;
    }

    @Override
    public boolean isAir(BlockPos pos) {
        return stateAt(pos).isAir();
    }

    @Override
    public boolean isReplaceable(BlockPos pos) {
        BlockState state = stateAt(pos);
        return state.isAir() || state.canBeReplaced();
    }

    @Override
    public BlockState stateAt(BlockPos pos) {
        if (client.level == null) {
            return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        }
        return client.level.getBlockState(pos);
    }

    @Override
    public void lookAt(Vec3 target) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F;
        float targetPitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));

        float yaw;
        float pitch;
        if (config.smoothLooking) {
            yaw = player.getYRot() + MathUtil.clamp(MathUtil.wrapDegrees(targetYaw - player.getYRot()), -35.0F, 35.0F);
            pitch = player.getXRot() + MathUtil.clamp(targetPitch - player.getXRot(), -25.0F, 25.0F);
        } else {
            yaw = targetYaw;
            pitch = targetPitch;
        }
        pitch = MathUtil.clamp(pitch, -90.0F, 90.0F);

        player.setYRot(yaw);
        player.setXRot(pitch);
        player.setYHeadRot(yaw);
    }

    @Override
    public boolean lookAligned(Vec3 target, double toleranceDegrees) {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        Vec3 wanted = target.subtract(player.getEyePosition());
        if (wanted.lengthSqr() < 1.0E-6) {
            return true;
        }
        double dot = player.getLookAngle().normalize().dot(wanted.normalize());
        return dot >= Math.cos(Math.toRadians(toleranceDegrees));
    }

    @Override
    public boolean breakBlockTick(BlockPos pos) {
        LocalPlayer player = client.player;
        MultiPlayerGameMode gameMode = client.gameMode;
        if (player == null || gameMode == null || client.level == null) {
            return false;
        }
        if (!config.autoTool || creative()) {
            return doBreak(gameMode, player, pos);
        }
        selectBestTool(pos);
        return doBreak(gameMode, player, pos);
    }

    private boolean doBreak(MultiPlayerGameMode gameMode, LocalPlayer player, BlockPos pos) {
        Direction side = facing(pos);
        if (!pos.equals(breaking)) {
            breaking = pos;
            gameMode.startDestroyBlock(pos, side);
        } else {
            gameMode.continueDestroyBlock(pos, side);
        }
        return client.level != null && client.level.getBlockState(pos).isAir();
    }

    @Override
    public int breakProgress() {
        MultiPlayerGameMode gameMode = client.gameMode;
        return gameMode == null ? 0 : gameMode.getDestroyStage();
    }

    @Override
    public boolean isBreakable(BlockPos pos) {
        if (client.level == null) {
            return false;
        }
        BlockState state = client.level.getBlockState(pos);
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        return state.getDestroySpeed(client.level, pos) >= 0.0F;
    }

    @Override
    public boolean placeBlock(BlockPos pos, Block block) {
        LocalPlayer player = client.player;
        MultiPlayerGameMode gameMode = client.gameMode;
        if (player == null || gameMode == null || client.level == null) {
            return false;
        }
        if (!ensureHeld(block)) {
            return false;
        }

        BlockPos support = null;
        Direction face = null;
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = pos.relative(direction);
            if (!client.level.isLoaded(neighbour)) {
                continue;
            }
            BlockState state = client.level.getBlockState(neighbour);
            VoxelShape shape = state.getCollisionShape(client.level, neighbour);
            if (!shape.isEmpty()) {
                support = neighbour;
                face = direction.getOpposite();
                break;
            }
        }
        if (support == null) {
            return false;
        }

        Vec3 hit = Vec3.atCenterOf(support).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        BlockHitResult hitResult = new BlockHitResult(hit, face, support, false);
        InteractionResult result = gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hitResult);
        return result.consumesAction();
    }

    @Override
    public boolean ensureHeld(Block block) {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        ItemStack wanted = new ItemStack(block);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, wanted)) {
                if (player.getInventory().getSelectedSlot() != slot) {
                    player.getInventory().setSelectedSlot(slot);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean hasMaterial(Block block) {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        if (creative()) {
            return true;
        }
        ItemStack wanted = new ItemStack(block);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, wanted)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean creative() {
        LocalPlayer player = client.player;
        return player != null && player.isCreative();
    }

    @Override
    public void message(String text) {
        LocalPlayer player = client.player;
        if (player != null) {
            player.sendSystemMessage(Component.literal("[Automaton] " + text));
        }
    }

    @Override
    public void overlay(String text) {
        LocalPlayer player = client.player;
        if (player != null && config.showActionBar) {
            player.sendOverlayMessage(Component.literal(text));
        }
    }

    private void selectBestTool(BlockPos pos) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        BlockState state = client.level.getBlockState(pos);
        int bestSlot = -1;
        float bestSpeed = 1.0F;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = slot;
            }
        }
        if (bestSlot >= 0 && player.getInventory().getSelectedSlot() != bestSlot) {
            player.getInventory().setSelectedSlot(bestSlot);
        }
    }

    /** 玩家眼睛在目标方块的哪一侧，用于给挖掘一个合理的受力面。 */
    private Direction facing(BlockPos pos) {
        LocalPlayer player = client.player;
        if (player == null) {
            return Direction.UP;
        }
        Vec3 eye = player.getEyePosition();
        double dx = eye.x - (pos.getX() + 0.5);
        double dy = eye.y - (pos.getY() + 0.5);
        double dz = eye.z - (pos.getZ() + 0.5);
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        double az = Math.abs(dz);
        if (ax >= ay && ax >= az) {
            return dx > 0 ? Direction.EAST : Direction.WEST;
        }
        if (ay >= az) {
            return dy > 0 ? Direction.UP : Direction.DOWN;
        }
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }
}

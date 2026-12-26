package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.util.MathUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 真实客户端动作实现：直接走原版交互链路（MultiPlayerGameMode + 视线），
 * 不伪造数据包，服务端看到的和玩家手动操作是同一条路径。
 */
public final class ClientPlayerActions implements PlayerActions {
    private final Minecraft client;
    private final AutomatonConfig config;
    private final WalkController walker;
    private final RestockController restock;
    private BlockPos breaking;

    /** 寻路过程中改动过的地形，按发生顺序记录，结束时倒序恢复。 */
    private final List<TerrainEdit> terrainEdits = new ArrayList<>();
    private final Set<BlockPos> terrainEditIndex = new HashSet<>();
    private int restoreCursor = -1;
    private int restoreTicks;
    private boolean restoring;

    public ClientPlayerActions(Minecraft client, AutomatonConfig config) {
        this.client = client;
        this.config = config;
        this.walker = new WalkController(client, config, this);
        this.restock = new RestockController(client, config, walker, this);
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
        if (!selectBestTool(pos)) {
            if (!canMineByHand(pos)) {
                // 需要正确工具且背包里没有可用的，交给任务层去补工具/暂停
                return false;
            }
            // 徒手能挖的方块：先把手里的坏工具/不合适的工具换成空手，避免白掉耐久
            holdBareHand();
        }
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
    public boolean isUnbreakable(BlockPos pos) {
        if (client.level == null) {
            return false;
        }
        BlockState state = client.level.getBlockState(pos);
        return !state.isAir() && state.getDestroySpeed(client.level, pos) < 0.0F;
    }

    @Override
    public boolean canMineByHand(BlockPos pos) {
        if (client.level == null) {
            return false;
        }
        BlockState state = client.level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.getDestroySpeed(client.level, pos) < 0.0F) {
            return false;
        }
        // 原版语义：不需要“正确工具”才掉落，徒手就能挖到东西
        return !state.requiresCorrectToolForDrops();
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
        Inventory inventory = player.getInventory();
        ItemStack wanted = new ItemStack(block);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, wanted)) {
                if (inventory.getSelectedSlot() != slot) {
                    inventory.setSelectedSlot(slot);
                }
                return true;
            }
        }
        // 主背包里找同款，再用“数字键交换”把它换到快捷栏空位
        for (int slot = 9; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, wanted)) {
                return swapToHotbar(player, slot);
            }
        }
        return false;
    }

    /** 用原版 SWAP（数字键）把主背包槽位换到快捷栏；优先空位，否则换当前选中格。 */
    private boolean swapToHotbar(LocalPlayer player, int inventorySlot) {
        MultiPlayerGameMode gameMode = client.gameMode;
        if (gameMode == null) {
            return false;
        }
        Inventory inventory = player.getInventory();
        int hotbar = -1;
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                hotbar = slot;
                break;
            }
        }
        if (hotbar < 0) {
            hotbar = inventory.getSelectedSlot();
        }
        int menuSlot = menuSlotOf(player, inventory, inventorySlot);
        if (menuSlot < 0) {
            return false;
        }
        gameMode.handleContainerInput(player.inventoryMenu.containerId, menuSlot, hotbar, ContainerInput.SWAP, player);
        inventory.setSelectedSlot(hotbar);
        return true;
    }

    /** 找到背包槽位在玩家物品栏菜单里的槽位号，避免硬编码 9..44 的偏移。 */
    private int menuSlotOf(LocalPlayer player, Inventory inventory, int inventorySlot) {
        for (int i = 0; i < player.inventoryMenu.slots.size(); i++) {
            Slot slot = player.inventoryMenu.slots.get(i);
            if (slot.container == inventory && slot.index == inventorySlot) {
                return i;
            }
        }
        return -1;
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
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, wanted)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public WalkStatus walkTo(BlockPos target) {
        WalkStatus status = walker.tick(target);
        if (status == WalkStatus.MOVING) {
            // 走动会中断当前破坏进度，回到目标后重新开始
            breaking = null;
        }
        return status;
    }

    @Override
    public void pauseMovement() {
        walker.pauseMovement();
    }

    @Override
    public void stopWalking() {
        walker.stop();
    }

    @Override
    public boolean isRestocking() {
        return restock.isRestocking();
    }

    @Override
    public RestockStatus restock(Block block, int needed) {
        ItemStack wanted = new ItemStack(block);
        return restock.tick(stack -> !stack.isEmpty() && ItemStack.isSameItem(stack, wanted),
                block.getName().getString(), needed);
    }

    @Override
    public boolean hasUsableTool(BlockPos pos) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return false;
        }
        BlockState state = client.level.getBlockState(pos);
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (isUsableTool(inventory.getItem(slot), state)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public RestockStatus restockTool(BlockPos pos) {
        if (client.level == null) {
            return RestockStatus.UNAVAILABLE;
        }
        BlockState state = client.level.getBlockState(pos);
        // 箱子里挑“第一个耐久超过 1/4 且适合该方块”的工具
        return restock.tick(stack -> isUsableTool(stack, state) && hasDurability(stack, true),
                "适合该方块的耐久工具", 1);
    }

    @Override
    public boolean breakForPath(BlockPos pos) {
        if (client.level == null) {
            return false;
        }
        BlockState before = client.level.getBlockState(pos);
        boolean gone = breakBlockRaw(pos);
        if (gone && !before.isAir()) {
            recordEdit(pos, before, null);
        }
        return gone;
    }

    @Override
    public boolean placeForPath(BlockPos pos) {
        LocalPlayer player = client.player;
        MultiPlayerGameMode gameMode = client.gameMode;
        if (player == null || gameMode == null || client.level == null) {
            return false;
        }
        if (!client.level.getBlockState(pos).getCollisionShape(client.level, pos).isEmpty()) {
            return true;
        }
        Block material = findPlaceBlock(player);
        if (material == null || !ensureHeld(material)) {
            return false;
        }
        BlockPos support = null;
        Direction face = null;
        for (Direction direction : Direction.values()) {
            BlockPos neighbour = pos.relative(direction);
            if (!client.level.isLoaded(neighbour)) {
                continue;
            }
            if (!client.level.getBlockState(neighbour).getCollisionShape(client.level, neighbour).isEmpty()) {
                support = neighbour;
                face = direction.getOpposite();
                break;
            }
        }
        if (support == null) {
            return false;
        }
        Vec3 hit = Vec3.atCenterOf(support).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        lookAtExact(hit);
        gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, support, false));
        boolean placed = !client.level.getBlockState(pos).getCollisionShape(client.level, pos).isEmpty();
        if (placed) {
            recordEdit(pos, null, client.level.getBlockState(pos));
        }
        return placed;
    }

    @Override
    public boolean hasTerrainEdits() {
        return !terrainEdits.isEmpty();
    }

    @Override
    public void restoreTerrainTick() {
        LocalPlayer player = client.player;
        if (player == null || client.level == null || terrainEdits.isEmpty()) {
            terrainEdits.clear();
            terrainEditIndex.clear();
            restoreCursor = -1;
            return;
        }
        if (restoreCursor < 0) {
            restoreCursor = terrainEdits.size() - 1;
            restoreTicks = 0;
            message("所有任务已完成，开始恢复地形：" + terrainEdits.size() + " 处改动");
            walker.setEditing(false);
        }

        while (restoreCursor >= 0) {
            TerrainEdit edit = terrainEdits.get(restoreCursor);
            BlockState current = client.level.getBlockState(edit.pos);

            // 玩家正占着这一格：先跳过，避免把自己埋了/摔下去
            if (player.blockPosition().equals(edit.pos) || player.blockPosition().above().equals(edit.pos)
                    || player.blockPosition().below().equals(edit.pos)) {
                restoreCursor--;
                continue;
            }
            if (!canReach(edit.pos)) {
                walker.setEditing(false);
                WalkStatus walk = walker.tick(edit.pos);
                if (walk == WalkStatus.MOVING) {
                    return;
                }
                if (walk != WalkStatus.ARRIVED) {
                    restoreCursor--;
                    continue;
                }
                return;
            }

            if (++restoreTicks > 200) {
                restoreCursor--;
                restoreTicks = 0;
                continue;
            }
            if (edit.before == null) {
                if (current.isAir()) {
                    restoreCursor--;
                    restoreTicks = 0;
                    continue;
                }
                if (current.getBlock() != edit.after.getBlock()) {
                    restoreCursor--;
                    restoreTicks = 0;
                    continue;
                }
                if (!breakBlockRaw(edit.pos)) {
                    return;
                }
                restoreCursor--;
                restoreTicks = 0;
                continue;
            }

            // 挖开的缺口：原样放回去
            if (current.getBlock() == edit.before.getBlock() && !current.isAir()) {
                restoreCursor--;
                restoreTicks = 0;
                continue;
            }
            if (!current.isAir() || !ensureHeld(edit.before.getBlock())) {
                restoreCursor--;
                restoreTicks = 0;
                continue;
            }
            placeBlock(edit.pos, edit.before.getBlock());
            restoreCursor--;
            restoreTicks = 0;
            return;
        }

        message("地形恢复完成：" + terrainEdits.size() + " 处改动已处理");
        terrainEdits.clear();
        terrainEditIndex.clear();
        restoring = false;
        restoreCursor = -1;
        restoreTicks = 0;
        walker.setEditing(true);
    }

    private boolean breakBlockRaw(BlockPos pos) {
        LocalPlayer player = client.player;
        MultiPlayerGameMode gameMode = client.gameMode;
        if (player == null || gameMode == null || client.level == null) {
            return false;
        }
        if (client.level.getBlockState(pos).isAir()) {
            return true;
        }
        lookAtExact(Vec3.atCenterOf(pos));
        if (config.autoTool && !creative()) {
            boolean tool = selectBestTool(pos);
            if (!tool) {
                if (!canMineByHand(pos)) {
                    return false;
                }
                holdBareHand();
            }
        }
        doBreak(gameMode, player, pos);
        return client.level.getBlockState(pos).isAir();
    }

    private void recordEdit(BlockPos pos, BlockState before, BlockState after) {
        if (!terrainEditIndex.add(pos)) {
            return;
        }
        terrainEdits.add(new TerrainEdit(pos, before, after));
    }

    private static final class TerrainEdit {
        private final BlockPos pos;
        private final BlockState before;
        private final BlockState after;

        private TerrainEdit(BlockPos pos, BlockState before, BlockState after) {
            this.pos = pos;
            this.before = before;
            this.after = after;
        }

    }

    @Override
    public boolean hasPlaceMaterial() {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).getItem() instanceof BlockItem) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void halt() {
        walker.stop();
        restock.cancel();
    }

    /** 把视线精确对准一个点（挖穿/搭桥时需要俯仰角）。 */
    private void lookAtExact(Vec3 target) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        Vec3 diff = target.subtract(player.getEyePosition());
        double horizontal = Math.hypot(diff.x, diff.z);
        float yaw = (float) Math.toDegrees(Math.atan2(diff.z, diff.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Math.atan2(diff.y, horizontal));
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setXRot(pitch);
    }

    /** 背包里第一个可放置的方块材料（方块物品）。 */
    private static Block findPlaceBlock(LocalPlayer player) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem) {
                return blockItem.getBlock();
            }
        }
        return null;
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

    /** 从整个背包（0-35）挑对当前方块挖掘速度最高、且耐久不低于 1/4 的工具。 */
    private boolean selectBestTool(BlockPos pos) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            return false;
        }
        BlockState state = client.level.getBlockState(pos);
        Inventory inventory = player.getInventory();
        int bestSlot = -1;
        float bestSpeed = 1.0F;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!isUsableTool(stack, state)) {
                continue;
            }
            float speed = stack.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = slot;
            }
        }
        if (bestSlot < 0) {
            return false;
        }
        if (bestSlot < 9) {
            if (inventory.getSelectedSlot() != bestSlot) {
                inventory.setSelectedSlot(bestSlot);
            }
            return true;
        }
        return swapToHotbar(player, bestSlot);
    }

    /** 把主手换成空手（或非耐久物品），避免用快坏的/不合适的工具徒手敲方块掉耐久。 */
    private void holdBareHand() {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        Inventory inventory = player.getInventory();
        if (!inventory.getItem(inventory.getSelectedSlot()).isDamageableItem()) {
            return;
        }
        for (int slot = 0; slot < 9; slot++) {
            if (!inventory.getItem(slot).isDamageableItem()) {
                inventory.setSelectedSlot(slot);
                return;
            }
        }
        // 快捷栏全是耐久物品：没有干净的空手可用，只能用当前格继续
    }

    /** 能有效挖这个方块、且剩余耐久不低于 1/4 的工具。 */
    private boolean isUsableTool(ItemStack stack, BlockState state) {
        if (stack.isEmpty()) {
            return false;
        }
        if (stack.getDestroySpeed(state) <= 1.0F) {
            return false;
        }
        return hasDurability(stack, false);
    }

    /**
     * @param strict true 表示必须“严格大于 1/4”（从箱子补货时用），
     *               false 表示“不低于 1/4”（背包里选工具时用）
     */
    private boolean hasDurability(ItemStack stack, boolean strict) {
        if (!stack.isDamageableItem()) {
            return true;
        }
        int max = stack.getMaxDamage();
        if (max <= 0) {
            return true;
        }
        int remaining = max - stack.getDamageValue();
        return strict ? remaining * 4 > max : remaining * 4 >= max;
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

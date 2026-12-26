package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.oolongmen.automaton.config.AutomatonConfig;

import java.util.List;
import java.util.function.Predicate;

/**
 * 材料/工具不足时按配置顺序前往箱子/木桶取货。
 * <p>
 * 流程：走到箱子旁 → 右键打开（原版界面，会短暂显示）→ shift-click 把目标物品移进背包 →
 * 发送原版关闭容器包 → 继续任务。打开界面期间引擎不会因为“鼠标未锁定”而暂停。
 */
public final class RestockController {
    private enum Phase {
        IDLE,
        WALKING,
        OPENING,
        WAITING,
        TAKING,
        CLOSING
    }

    private final Minecraft client;
    private final AutomatonConfig config;
    private final WalkController walker;
    private final PlayerActions actions;

    private Phase phase = Phase.IDLE;
    private Predicate<ItemStack> wanted;
    private String label = "";
    private int targetCount = 1;
    private int chestIndex;
    private int timer;
    private int lastCount;
    private int stalled;
    private boolean closeSent;

    public RestockController(Minecraft client, AutomatonConfig config, WalkController walker, PlayerActions actions) {
        this.client = client;
        this.config = config;
        this.walker = walker;
        this.actions = actions;
    }

    public boolean isRestocking() {
        return phase != Phase.IDLE;
    }

    public void cancel() {
        forceClose();
        walker.stop();
        phase = Phase.IDLE;
        wanted = null;
        timer = 0;
    }

    /** 如果当前开着箱子界面，发原版关闭包，避免把界面留给玩家。 */
    private void forceClose() {
        LocalPlayer player = client.player;
        if (player != null && player.containerMenu instanceof ChestMenu) {
            player.closeContainer();
        }
    }

    /**
     * @param wanted 要取的物品条件（方块按物品匹配，工具按“适合当前方块且耐久合格”匹配）
     * @param label  聊天栏里显示的名字
     * @param needed 需要凑到的数量
     */
    public RestockStatus tick(Predicate<ItemStack> wanted, String label, int needed) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        MultiPlayerGameMode gameMode = client.gameMode;
        if (player == null || level == null || gameMode == null) {
            return RestockStatus.FAILED;
        }
        if (player.isCreative()) {
            return RestockStatus.READY;
        }
        if (count(player) > 0) {
            reset();
            return RestockStatus.READY;
        }
        if (!config.autoRestock) {
            return RestockStatus.UNAVAILABLE;
        }
        List<BlockPos> chests = config.chestPositions();
        if (chests.isEmpty()) {
            return RestockStatus.UNAVAILABLE;
        }
        if (phase == Phase.IDLE) {
            this.wanted = wanted;
            this.label = label;
            targetCount = Math.max(1, needed);
            chestIndex = 0;
            timer = 0;
            stalled = 0;
            lastCount = 0;
            closeSent = false;
            // 如果玩家手动开着别的容器，先关掉，否则无法走路和开箱
            forceClose();
            phase = Phase.WALKING;
        }
        Predicate<ItemStack> filter = this.wanted;

        switch (phase) {
            case WALKING -> {
                if (chestIndex >= chests.size()) {
                    return fail("所有箱子都不可用或没有 " + label);
                }
                BlockPos chest = chests.get(chestIndex);
                if (!isChest(level, chest)) {
                    chestIndex++;
                    return RestockStatus.BUSY;
                }
                walker.setEditing(false);
                WalkStatus status = walker.tick(chest);
                if (status == WalkStatus.ARRIVED) {
                    phase = Phase.OPENING;
                    timer = 0;
                    return RestockStatus.BUSY;
                }
                if (status == WalkStatus.MOVING) {
                    return RestockStatus.BUSY;
                }
                // 到不了这个箱子，换下一个
                say("无法到达箱子 " + format(chest) + "，尝试下一个");
                forceClose();
                chestIndex++;
                return RestockStatus.BUSY;
            }
            case OPENING -> {
                BlockPos chest = chests.get(Math.min(chestIndex, chests.size() - 1));
                if (timer++ > 30) {
                    say("打开箱子超时: " + format(chest));
                    chestIndex++;
                    phase = Phase.WALKING;
                    return RestockStatus.BUSY;
                }
                if (!actions.canReach(chest)) {
                    phase = Phase.WALKING;
                    walker.stop();
                    return RestockStatus.BUSY;
                }
                Vec3 eye = player.getEyePosition();
                Vec3 center = Vec3.atCenterOf(chest);
                Direction face = faceTowards(center, eye);
                player.sendOverlayMessage(Component.literal("Automaton: 打开箱子"));
                gameMode.useItemOn(player, InteractionHand.MAIN_HAND, new BlockHitResult(center, face, chest, false));
                phase = Phase.WAITING;
                timer = 0;
                return RestockStatus.BUSY;
            }
            case WAITING -> {
                if (player.containerMenu instanceof ChestMenu menu && menu.slots.size() >= 27) {
                    phase = Phase.TAKING;
                    timer = 0;
                    lastCount = count(player);
                    stalled = 0;
                    return RestockStatus.BUSY;
                }
                if (timer++ > 60) {
                    say("箱子没有打开，尝试下一个");
                    forceClose();
                    chestIndex++;
                    phase = Phase.WALKING;
                    return RestockStatus.BUSY;
                }
                return RestockStatus.BUSY;
            }
            case TAKING -> {
                if (!(player.containerMenu instanceof ChestMenu menu)) {
                    phase = Phase.CLOSING;
                    closeSent = false;
                    timer = 0;
                    return RestockStatus.BUSY;
                }
                if (timer++ > 400) {
                    phase = Phase.CLOSING;
                    closeSent = false;
                    return RestockStatus.BUSY;
                }
                if (timer % 3 != 0) {
                    return RestockStatus.BUSY;
                }
                int current = count(player);
                if (current >= targetCount) {
                    phase = Phase.CLOSING;
                    closeSent = false;
                    return RestockStatus.BUSY;
                }
                int chestSlots = Math.max(0, menu.slots.size() - 36);
                for (int slot = 0; slot < chestSlots; slot++) {
                    ItemStack stack = menu.slots.get(slot).getItem();
                    if (!stack.isEmpty() && filter.test(stack)) {
                        gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.QUICK_MOVE, player);
                        if (count(player) == lastCount) {
                            if (++stalled > 12) {
                                phase = Phase.CLOSING;
                                closeSent = false;
                                say("背包已满，无法继续取 " + label);
                            }
                        } else {
                            lastCount = count(player);
                            stalled = 0;
                        }
                        return RestockStatus.BUSY;
                    }
                }
                // 箱子里已经没有符合条件的物品了
                phase = Phase.CLOSING;
                closeSent = false;
                return RestockStatus.BUSY;
            }
            case CLOSING -> {
                if (!closeSent) {
                    player.closeContainer();
                    closeSent = true;
                    timer = 0;
                }
                if (!(player.containerMenu instanceof ChestMenu) || timer++ > 40) {
                    if (count(player) > 0) {
                        reset();
                        return RestockStatus.READY;
                    }
                    say("箱子 " + format(chests.get(Math.min(chestIndex, chests.size() - 1)))
                            + " 里没有 " + label);
                    chestIndex++;
                    phase = Phase.WALKING;
                    timer = 0;
                }
                return RestockStatus.BUSY;
            }
            default -> {
                return RestockStatus.READY;
            }
        }
    }

    private RestockStatus fail(String reason) {
        say(reason);
        reset();
        return RestockStatus.FAILED;
    }

    private void reset() {
        phase = Phase.IDLE;
        wanted = null;
        label = "";
        timer = 0;
        stalled = 0;
        closeSent = false;
        walker.stop();
    }

    private int count(LocalPlayer player) {
        int total = 0;
        Predicate<ItemStack> filter = wanted;
        if (filter == null) {
            return 0;
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private boolean isChest(ClientLevel level, BlockPos pos) {
        Block blockAt = level.getBlockState(pos).getBlock();
        return blockAt == Blocks.CHEST || blockAt == Blocks.BARREL;
    }

    private Direction faceTowards(Vec3 target, Vec3 from) {
        double dx = from.x - target.x;
        double dy = from.y - target.y;
        double dz = from.z - target.z;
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

    private String format(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private void say(String text) {
        LocalPlayer player = client.player;
        if (player != null) {
            player.sendSystemMessage(Component.literal("[Automaton] " + text));
        }
    }
}

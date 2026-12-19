package net.oolongmen.automaton.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.oolongmen.automaton.AutomatonClient;
import net.oolongmen.automaton.bot.AutomationEngine;
import net.oolongmen.automaton.selection.BlockSelection;
import net.oolongmen.automaton.task.impl.BuildRepeatTask;
import net.oolongmen.automaton.task.impl.FillAreaTask;
import net.oolongmen.automaton.task.impl.MineAreaTask;
import net.oolongmen.automaton.util.BlockLookup;
import net.oolongmen.automaton.util.Directions;

import java.util.List;
import java.util.function.Predicate;

/**
 * /automaton 客户端指令。纯客户端指令不会发到服务端，因此在任何服务器都能用。
 */
public final class AutomatonCommand {
    private AutomatonCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommands.literal("automaton")
                .then(ClientCommands.literal("pos1").executes(ctx -> setCorner(ctx.getSource(), true)))
                .then(ClientCommands.literal("pos2").executes(ctx -> setCorner(ctx.getSource(), false)))
                .then(ClientCommands.literal("clear").executes(ctx -> clear(ctx.getSource())))
                .then(ClientCommands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(ClientCommands.literal("stop").executes(ctx -> {
                    AutomationEngine.get().stop(null);
                    return 1;
                }))
                .then(ClientCommands.literal("pause").executes(ctx -> {
                    AutomationEngine.get().pause();
                    return 1;
                }))
                .then(ClientCommands.literal("resume").executes(ctx -> {
                    AutomationEngine.get().resume();
                    return 1;
                }))
                .then(ClientCommands.literal("mine")
                        .executes(ctx -> mine(ctx.getSource(), null))
                        .then(ClientCommands.argument("block", StringArgumentType.word())
                                .executes(ctx -> mine(ctx.getSource(), StringArgumentType.getString(ctx, "block")))))
                .then(ClientCommands.literal("fill")
                        .then(ClientCommands.argument("block", StringArgumentType.word())
                                .executes(ctx -> fill(ctx.getSource(), StringArgumentType.getString(ctx, "block")))))
                .then(ClientCommands.literal("build").then(buildArguments()))
                .then(ClientCommands.literal("chest")
                        .then(ClientCommands.literal("add")
                                .executes(ctx -> chestAdd(ctx.getSource(), null, null, null))
                                .then(ClientCommands.argument("x", StringArgumentType.word())
                                        .then(ClientCommands.argument("y", StringArgumentType.word())
                                                .then(ClientCommands.argument("z", StringArgumentType.word())
                                                        .executes(ctx -> chestAdd(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "x"),
                                                                StringArgumentType.getString(ctx, "y"),
                                                                StringArgumentType.getString(ctx, "z")))))))
                        .then(ClientCommands.literal("list").executes(ctx -> chestList(ctx.getSource())))
                        .then(ClientCommands.literal("clear").executes(ctx -> chestClear(ctx.getSource()))))
                .then(ClientCommands.literal("delay")
                        .then(ClientCommands.argument("ticks", IntegerArgumentType.integer(0, 40))
                                .executes(ctx -> {
                                    int ticks = IntegerArgumentType.getInteger(ctx, "ticks");
                                    AutomatonClient.config().actionDelayTicks = ticks;
                                    AutomatonClient.config().save();
                                    ctx.getSource().sendFeedback(Component.literal("动作间隔已设为 " + ticks + " tick"));
                                    return 1;
                                })))
                .then(ClientCommands.literal("volume")
                        .then(ClientCommands.argument("blocks", IntegerArgumentType.integer(1, 262144))
                                .executes(ctx -> {
                                    int volume = IntegerArgumentType.getInteger(ctx, "blocks");
                                    AutomatonClient.config().maxSelectionVolume = volume;
                                    AutomatonClient.config().save();
                                    ctx.getSource().sendFeedback(Component.literal("选区上限已设为 " + volume + " 格"));
                                    return 1;
                                }))));
    }

    private static ArgumentBuilder<FabricClientCommandSource, ?> buildArguments() {
        return ClientCommands.argument("pattern", StringArgumentType.word())
                .then(ClientCommands.argument("direction", StringArgumentType.word())
                        .then(ClientCommands.argument("length", IntegerArgumentType.integer(1, 4096))
                                .then(ClientCommands.argument("height", IntegerArgumentType.integer(1, 64))
                                        .then(ClientCommands.argument("block", StringArgumentType.word())
                                                .executes(ctx -> build(
                                                        ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "pattern"),
                                                        StringArgumentType.getString(ctx, "direction"),
                                                        IntegerArgumentType.getInteger(ctx, "length"),
                                                        IntegerArgumentType.getInteger(ctx, "height"),
                                                        StringArgumentType.getString(ctx, "block")))))));
    }

    private static int setCorner(FabricClientCommandSource source, boolean first) {
        BlockPos pos = source.getPlayer().blockPosition();
        BlockSelection selection = AutomatonClient.selection();
        if (first) {
            selection.setFirst(pos);
        } else {
            selection.setSecond(pos);
        }
        source.sendFeedback(Component.literal((first ? "角点 1" : "角点 2") + " 已设为 " + pos.toShortString()
                + (selection.isComplete() ? "，选区 " + selection.volume() + " 格" : "")));
        return 1;
    }

    private static int clear(FabricClientCommandSource source) {
        AutomatonClient.selection().clear();
        source.sendFeedback(Component.literal("选区已清空"));
        return 1;
    }

    private static int status(FabricClientCommandSource source) {
        AutomationEngine engine = AutomationEngine.get();
        BlockSelection selection = AutomatonClient.selection();
        String taskName = engine.currentTask();
        String text = "状态: " + engine.state()
                + " | 当前: " + (taskName.isEmpty() ? "无" : taskName)
                + " | 队列: " + engine.queued()
                + " | 选区: " + (selection.isComplete() ? selection.volume() + " 格" : "未选择");
        source.sendFeedback(Component.literal(text).withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int mine(FabricClientCommandSource source, String blockName) {
        BlockSelection selection = requireSelection(source);
        if (selection == null) {
            return 0;
        }
        Block block = null;
        if (blockName != null) {
            block = BlockLookup.find(blockName);
            if (block == null) {
                source.sendError(Component.literal("未知方块: " + blockName));
                return 0;
            }
        }
        Block resolved = block;
        Predicate<BlockState> filter = resolved == null
                ? state -> !state.isAir()
                : state -> state.getBlock() == resolved;

        AutomationEngine.get().enqueue(new MineAreaTask(selection, filter));
        return 1;
    }

    private static int fill(FabricClientCommandSource source, String blockName) {
        BlockSelection selection = requireSelection(source);
        if (selection == null) {
            return 0;
        }
        Block block = BlockLookup.find(blockName);
        if (block == null) {
            source.sendError(Component.literal("未知方块: " + blockName));
            return 0;
        }
        AutomationEngine.get().enqueue(new FillAreaTask(selection, block));
        return 1;
    }

    private static int build(FabricClientCommandSource source, String patternName, String directionName,
                             int length, int height, String blockName) {
        BuildRepeatTask.Pattern pattern = BuildRepeatTask.Pattern.parse(patternName);
        if (pattern == null) {
            source.sendError(Component.literal("未知样式，可用 wall / floor / pillar"));
            return 0;
        }
        Direction direction = Directions.parse(directionName);
        if (direction == null) {
            source.sendError(Component.literal("未知方向，可用 north / south / east / west / up / down"));
            return 0;
        }
        Block block = BlockLookup.find(blockName);
        if (block == null) {
            source.sendError(Component.literal("未知方块: " + blockName));
            return 0;
        }

        BlockPos playerPos = source.getPlayer().blockPosition();
        BlockPos anchor = switch (direction) {
            case UP -> playerPos.above(2);
            case DOWN -> playerPos.below();
            default -> playerPos.relative(direction);
        };
        AutomationEngine.get().enqueue(new BuildRepeatTask(anchor, direction, length, height, pattern, block));
        return 1;
    }

    private static int chestAdd(FabricClientCommandSource source, String x, String y, String z) {
        BlockPos pos;
        if (x == null) {
            HitResult hit = Minecraft.getInstance().hitResult;
            if (!(hit instanceof BlockHitResult blockHit)) {
                source.sendError(Component.literal("请先用准星对准箱子或木桶，或输入坐标：/automaton chest add <x> <y> <z>"));
                return 0;
            }
            pos = blockHit.getBlockPos();
        } else {
            BlockPos base = source.getPlayer().blockPosition();
            try {
                pos = BlockPos.containing(coordinate(x, base.getX()),
                        coordinate(y, base.getY()),
                        coordinate(z, base.getZ()));
            } catch (NumberFormatException e) {
                source.sendError(Component.literal("坐标格式不对，支持绝对坐标或 ~ / ~5 这样的相对坐标"));
                return 0;
            }
        }

        if (!isChest(source, pos)) {
            source.sendError(Component.literal(pos.toShortString() + " 不是箱子或木桶"));
            return 0;
        }
        if (AutomatonClient.config().chestPositions().contains(pos)) {
            source.sendError(Component.literal("这个箱子已经在列表里了"));
            return 0;
        }
        if (AutomatonClient.config().chests.size() >= 32) {
            source.sendError(Component.literal("箱子最多登记 32 个，请先 /automaton chest clear"));
            return 0;
        }

        AutomatonClient.config().addChest(pos);
        AutomatonClient.config().save();
        int index = AutomatonClient.config().chests.size();
        source.sendFeedback(Component.literal("已添加补料箱子 #" + index + "：" + pos.toShortString()));
        return 1;
    }

    private static int chestList(FabricClientCommandSource source) {
        List<BlockPos> chests = AutomatonClient.config().chestPositions();
        if (chests.isEmpty()) {
            source.sendFeedback(Component.literal("还没有登记补料箱子，用 /automaton chest add 添加"));
            return 1;
        }
        StringBuilder text = new StringBuilder("补料顺序（共 " + chests.size() + " 个）：");
        for (int i = 0; i < chests.size(); i++) {
            text.append("\n ").append(i + 1).append(". ").append(chests.get(i).toShortString());
        }
        source.sendFeedback(Component.literal(text.toString()).withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int chestClear(FabricClientCommandSource source) {
        AutomatonClient.config().clearChests();
        AutomatonClient.config().save();
        source.sendFeedback(Component.literal("补料箱子列表已清空"));
        return 1;
    }

    /** 支持 "12"、"~"、"~5"、"~-3"；以玩家脚下方块为基准。 */
    private static double coordinate(String token, double base) {
        String text = token.trim();
        if (text.startsWith("~")) {
            if (text.length() == 1) {
                return base;
            }
            return base + Double.parseDouble(text.substring(1));
        }
        return Double.parseDouble(text);
    }

    private static boolean isChest(FabricClientCommandSource source, BlockPos pos) {
        if (source.getLevel() == null) {
            return false;
        }
        Block block = source.getLevel().getBlockState(pos).getBlock();
        return block == Blocks.CHEST || block == Blocks.BARREL;
    }

    private static BlockSelection requireSelection(FabricClientCommandSource source) {
        BlockSelection selection = AutomatonClient.selection();
        if (!selection.isComplete()) {
            source.sendError(Component.literal("请先用 /automaton pos1 和 /automaton pos2 选两个角点"));
            return null;
        }
        if (selection.volume() > AutomatonClient.config().maxSelectionVolume) {
            source.sendError(Component.literal("选区 " + selection.volume() + " 格，超过上限 "
                    + AutomatonClient.config().maxSelectionVolume + "，可用 /automaton volume 调整"));
            return null;
        }
        return selection;
    }
}

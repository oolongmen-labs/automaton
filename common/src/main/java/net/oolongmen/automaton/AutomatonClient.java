package net.oolongmen.automaton;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.oolongmen.automaton.bot.AutomationEngine;
import net.oolongmen.automaton.bot.ClientPlayerActions;
import net.oolongmen.automaton.command.AutomatonCommand;
import net.oolongmen.automaton.compat.InputCompat;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.selection.BlockSelection;

/**
 * 客户端入口。只注册三样东西：按键、指令、tick 回调。
 * 真正的工作都由 {@link AutomationEngine} 与具体任务完成。
 */
public final class AutomatonClient implements ClientModInitializer {
    private static final BlockSelection SELECTION = new BlockSelection();
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Automaton.MOD_ID, "main"));

    private static AutomatonConfig config;
    private static KeyMapping toggleKey;
    private static KeyMapping stopKey;

    @Override
    public void onInitializeClient() {
        config = AutomatonConfig.load();
        AutomationEngine.get().init(new ClientPlayerActions(Minecraft.getInstance(), config), config);

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.automaton.toggle", InputCompat.keyboard(), 71, CATEGORY));
        stopKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.automaton.stop", InputCompat.keyboard(), 72, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(AutomatonClient::onEndTick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> AutomatonCommand.register(dispatcher));

        Automaton.LOGGER.info("Automaton 已加载（纯客户端自动化）");
    }

    private static void onEndTick(Minecraft client) {
        while (toggleKey.consumeClick()) {
            AutomationEngine.get().toggle();
        }
        while (stopKey.consumeClick()) {
            AutomationEngine.get().stop("手动停止");
        }
        AutomationEngine.get().tick(client);
    }

    public static AutomatonConfig config() {
        return config;
    }

    public static BlockSelection selection() {
        return SELECTION;
    }
}

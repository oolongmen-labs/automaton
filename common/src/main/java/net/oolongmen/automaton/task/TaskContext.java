package net.oolongmen.automaton.task;

import net.oolongmen.automaton.bot.PlayerActions;
import net.oolongmen.automaton.config.AutomatonConfig;

/**
 * 任务运行时能拿到的一切：动作接口、配置。
 * 刻意不暴露 Minecraft 静态单例，方便以后换成“假人”实现或单测。
 */
public final class TaskContext {
    private final PlayerActions actions;
    private final AutomatonConfig config;

    public TaskContext(PlayerActions actions, AutomatonConfig config) {
        this.actions = actions;
        this.config = config;
    }

    public PlayerActions actions() {
        return actions;
    }

    public AutomatonConfig config() {
        return config;
    }
}

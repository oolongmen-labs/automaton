package net.oolongmen.automaton.bot;

import net.minecraft.client.Minecraft;
import net.oolongmen.automaton.config.AutomatonConfig;
import net.oolongmen.automaton.task.Task;
import net.oolongmen.automaton.task.TaskContext;
import net.oolongmen.automaton.task.TaskQueue;
import net.oolongmen.automaton.task.TaskStatus;

/**
 * 单例调度器：每个客户端 tick 推进一步，负责暂停、失败退出和进度显示。
 * 它不认识具体任务，只认识 Task 接口。
 */
public final class AutomationEngine {
    public enum State {
        IDLE,
        RUNNING,
        PAUSED
    }

    private static final AutomationEngine INSTANCE = new AutomationEngine();

    private final TaskQueue queue = new TaskQueue();
    private AutomatonConfig config;
    private TaskContext context;
    private State state = State.IDLE;
    private boolean taskStarted;
    private int actionBarCooldown;
    private float lastHealth = -1.0F;

    private AutomationEngine() {
    }

    public static AutomationEngine get() {
        return INSTANCE;
    }

    public void init(PlayerActions actions, AutomatonConfig config) {
        this.config = config;
        this.context = new TaskContext(actions, config);
        this.state = State.IDLE;
    }

    public State state() {
        return state;
    }

    public String currentTask() {
        Task task = queue.peek();
        return task == null ? "" : task.name();
    }

    public int queued() {
        return queue.size();
    }

    public void enqueue(Task task) {
        queue.add(task);
        if (state == State.IDLE) {
            state = State.RUNNING;
        }
        if (context != null) {
            context.actions().message("已加入任务: " + task.name() + "（队列 " + queue.size() + "）");
        }
    }

    public void pause() {
        if (state == State.RUNNING) {
            state = State.PAUSED;
            say("已暂停");
        }
    }

    public void resume() {
        if (state == State.PAUSED) {
            state = State.RUNNING;
            say("继续执行");
        }
    }

    public void toggle() {
        switch (state) {
            case IDLE -> say("空闲中，先添加任务");
            case RUNNING -> pause();
            case PAUSED -> resume();
        }
    }

    public void stop(String reason) {
        if (context != null) {
            Task current = queue.peek();
            if (current != null && taskStarted) {
                current.onStop(context, false);
            }
            context.actions().halt();
            if (!queue.isEmpty() || state != State.IDLE) {
                context.actions().message("已停止" + (reason == null || reason.isBlank() ? "" : "：" + reason));
            }
        }
        queue.clear();
        state = State.IDLE;
        taskStarted = false;
        actionBarCooldown = 0;
        lastHealth = -1.0F;
    }

    public void tick(Minecraft client) {
        if (config == null || context == null || state != State.RUNNING) {
            return;
        }
        if (client.player == null || client.level == null) {
            stop("已离开世界");
            return;
        }
        // 26.2 起 Minecraft 不再公开 screen 字段，用“鼠标是否被锁定”判断是否打开了界面。
        // 补料时需要打开箱子界面，这一段必须放行。
        if (config.pauseOnScreen && !client.mouseHandler.isMouseGrabbed() && !context.actions().isRestocking()) {
            context.actions().pauseMovement();
            return;
        }
        if (config.stopOnDamage && lastHealth >= 0.0F && client.player.getHealth() < lastHealth - 0.5F) {
            stop("玩家受伤");
            return;
        }
        lastHealth = client.player.getHealth();

        Task task = queue.peek();
        if (task == null) {
            // 队列空了但寻路留下过桥/挖洞：先把地形恢复，再回到空闲
            if (context.actions().hasTerrainEdits()) {
                context.actions().restoreTerrainTick();
                return;
            }
            state = State.IDLE;
            taskStarted = false;
            return;
        }
        if (!taskStarted) {
            taskStarted = true;
            task.onStart(context);
        }

        TaskStatus status = task.tick(context);
        if (status == TaskStatus.DONE) {
            task.onStop(context, true);
            context.actions().halt();
            context.actions().message("任务完成: " + task.name());
            queue.poll();
            taskStarted = false;
            if (queue.isEmpty()) {
                if (context.actions().hasTerrainEdits()) {
                    // 保持 RUNNING，下一 tick 进入地形恢复
                    return;
                }
                state = State.IDLE;
                context.actions().overlay("Automaton: 空闲");
            }
            return;
        }
        if (status == TaskStatus.PAUSED) {
            pause();
            return;
        }
        if (status == TaskStatus.FAILED) {
            task.onStop(context, false);
            stop("任务失败: " + task.name());
            return;
        }

        if (--actionBarCooldown <= 0) {
            actionBarCooldown = 10;
            String progress = task.progress();
            if (!progress.isBlank()) {
                context.actions().overlay("Automaton | " + task.name() + " | " + progress);
            }
        }
    }

    private void say(String text) {
        if (context != null) {
            context.actions().message(text);
        }
    }
}

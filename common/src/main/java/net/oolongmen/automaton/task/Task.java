package net.oolongmen.automaton.task;

/**
 * 一个可被引擎逐 tick 驱动的任务。
 * 实现类自己负责节流和状态机，引擎只负责调度与暂停。
 */
public interface Task {
    /** 用于指令反馈和日志的任务名。 */
    String name();

    /** 任务开始，通常在这里生成目标坐标列表。 */
    default void onStart(TaskContext context) {
    }

    /**
     * 每个客户端 tick 调用一次。
     * 返回 RUNNING 表示继续，DONE 表示完成，FAILED 表示放弃。
     */
    TaskStatus tick(TaskContext context);

    /** 任务结束（完成、失败或被手动停止）时调用。 */
    default void onStop(TaskContext context, boolean completed) {
    }

    /** 进度描述，用于动作栏。 */
    default String progress() {
        return "";
    }
}

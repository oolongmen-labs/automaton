package net.oolongmen.automaton.task;

public enum TaskStatus {
    /** 还需要继续 tick。 */
    RUNNING,
    /** 正常完成。 */
    DONE,
    /** 需要人工处理（如工具耗尽且箱子补不到），引擎暂停并保留任务。 */
    PAUSED,
    /** 无法继续，需要人工处理。 */
    FAILED
}

package net.oolongmen.automaton.task;

public enum TaskStatus {
    /** 还需要继续 tick。 */
    RUNNING,
    /** 正常完成。 */
    DONE,
    /** 无法继续，需要人工处理。 */
    FAILED
}

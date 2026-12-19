package net.oolongmen.automaton.bot;

/** 寻路一步的结果。任务层据此决定继续等待、跳过还是中止。 */
public enum WalkStatus {
    /** 已经能在当前位置操作目标。 */
    ARRIVED,
    /** 正在走，下一 tick 继续。 */
    MOVING,
    /** 找不到可行路线。 */
    NO_PATH,
    /** 有路线但走不动（被卡住、被推回、地形变化）。 */
    STUCK
}

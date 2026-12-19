package net.oolongmen.automaton.bot;

/** 补料状态。BUSY 表示正在走向箱子或正在翻箱子，任务应继续等待。 */
public enum RestockStatus {
    /** 背包里已经有可用材料。 */
    READY,
    /** 正在前往箱子/打开界面/取货。 */
    BUSY,
    /** 没有配置箱子，或箱子已全部试过仍没有该材料。 */
    UNAVAILABLE,
    /** 出现无法恢复的错误（例如背包已满）。 */
    FAILED
}

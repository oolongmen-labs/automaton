package net.oolongmen.automaton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 模组常量。保持无状态，方便其它类引用。
 */
public final class Automaton {
    public static final String MOD_ID = "automaton";
    public static final String MOD_NAME = "Automaton";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_NAME);

    private Automaton() {
    }
}

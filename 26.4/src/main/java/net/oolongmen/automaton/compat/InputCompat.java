package net.oolongmen.automaton.compat;

import com.mojang.blaze3d.platform.InputConstants;

/** 26.3 起键盘输入类型改名为 KEYBOARD。 */
public final class InputCompat {
    private InputCompat() {
    }

    public static InputConstants.Type keyboard() {
        return InputConstants.Type.KEYBOARD;
    }
}

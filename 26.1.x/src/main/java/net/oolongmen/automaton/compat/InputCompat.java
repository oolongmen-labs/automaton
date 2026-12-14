package net.oolongmen.automaton.compat;

import com.mojang.blaze3d.platform.InputConstants;

/** 26.1 / 26.2 的键盘输入类型叫 KEYSYM。 */
public final class InputCompat {
    private InputCompat() {
    }

    public static InputConstants.Type keyboard() {
        return InputConstants.Type.KEYSYM;
    }
}

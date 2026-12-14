package net.oolongmen.automaton.util;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

import java.util.Locale;

/** 把 "stone_bricks" / "minecraft:stone_bricks" 解析成 Block。 */
public final class BlockLookup {
    private BlockLookup() {
    }

    public static Block find(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String text = input.trim().toLowerCase(Locale.ROOT);
        Identifier id = text.contains(":") ? Identifier.tryParse(text) : Identifier.withDefaultNamespace(text);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        return BuiltInRegistries.BLOCK.getValue(id);
    }
}

package net.oolongmen.automaton.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.oolongmen.automaton.Automaton;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 运行参数。全部是“安全阀”，宁可慢一点，也不要一 tick 刷爆客户端。
 */
public final class AutomatonConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 单次选区最多处理的方块数，超过则拒绝执行，防止误选整个区块卡死。 */
    public int maxSelectionVolume = 32768;

    /** 每完成一次挖掘/放置后的冷却 tick，模拟人手节奏。 */
    public int actionDelayTicks = 2;

    /** 视线对齐容差（度），越小越像“人在瞄准”。 */
    public double lookToleranceDegrees = 4.0;

    /** 是否平滑转动视角，而不是瞬移。 */
    public boolean smoothLooking = true;

    /** 挖掘时自动换到最合适的工具。 */
    public boolean autoTool = true;

    /** 打开任何界面时暂停任务。 */
    public boolean pauseOnScreen = true;

    /** 玩家受伤时停止任务。 */
    public boolean stopOnDamage = true;

    /** 用动作栏显示当前任务进度。 */
    public boolean showActionBar = true;

    /** 同一个方块连续失败多少次后判定任务失败。 */
    public int maxBlockRetries = 4;

    /** 是否允许覆盖可替换方块（草、雪、水等）。 */
    public boolean replaceSoftBlocks = true;

    public static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(Automaton.MOD_ID + ".json");
    }

    public static AutomatonConfig load() {
        Path path = path();
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path)) {
                AutomatonConfig config = GSON.fromJson(reader, AutomatonConfig.class);
                if (config != null) {
                    config.sanitize();
                    return config;
                }
            } catch (IOException | RuntimeException e) {
                Automaton.LOGGER.warn("读取配置失败，使用默认值: {}", e.toString());
            }
        }
        AutomatonConfig config = new AutomatonConfig();
        config.save();
        return config;
    }

    public void save() {
        Path path = path();
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(path)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            Automaton.LOGGER.warn("保存配置失败: {}", e.toString());
        }
    }

    public void sanitize() {
        maxSelectionVolume = clamp(maxSelectionVolume, 1, 262_144);
        actionDelayTicks = clamp(actionDelayTicks, 0, 40);
        lookToleranceDegrees = Math.max(1.0, Math.min(30.0, lookToleranceDegrees));
        maxBlockRetries = clamp(maxBlockRetries, 1, 20);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

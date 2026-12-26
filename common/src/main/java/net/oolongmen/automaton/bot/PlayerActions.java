package net.oolongmen.automaton.bot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 任务与游戏世界之间的唯一接口。
 * 所有 Minecraft API 调用都收敛在实现类里，任务层只关心“能不能做、做成了没有”。
 */
public interface PlayerActions {
    /** 玩家眼睛/身体所在位置，用于排序目标。 */
    Vec3 playerPos();

    boolean canReach(BlockPos pos);

    boolean isAir(BlockPos pos);

    /** 草、雪、水等可以被直接替换的方块。 */
    boolean isReplaceable(BlockPos pos);

    BlockState stateAt(BlockPos pos);

    /** 把视线转向目标点（可平滑）。 */
    void lookAt(Vec3 target);

    boolean lookAligned(Vec3 target, double toleranceDegrees);

    /** 对目标方块推进一次挖掘，返回该方块是否已经消失。 */
    boolean breakBlockTick(BlockPos pos);

    /** 当前挖掘进度阶段（0-9），用于区分“敲不动”和“正在敲”。 */
    int breakProgress();

    /** 是否可以挖：排除流体与不可破坏方块。 */
    boolean isBreakable(BlockPos pos);

    /** 是否完全不可破坏（基岩、屏障等，硬度 < 0）。 */
    boolean isUnbreakable(BlockPos pos);

    /** 这个方块是否允许空手挖（不需要正确工具，徒手也能挖掉并拿到掉落物）。 */
    boolean canMineByHand(BlockPos pos);

    /** 尝试放置一个方块，返回这次交互是否被客户端接受。 */
    boolean placeBlock(BlockPos pos, Block block);

    /** 把指定方块换到主手，返回是否成功；会从整个背包（0-35 槽）找材料。 */
    boolean ensureHeld(Block block);

    /** 背包（含主背包）里是否有该方块。 */
    boolean hasMaterial(Block block);

    /** 走到能操作目标方块的位置；每 tick 调用一次，返回 MOVING 就继续等待。 */
    WalkStatus walkTo(BlockPos target);

    /** 松开行走按键（暂停/停止时调用）。 */
    void pauseMovement();

    /** 立即停止寻路并松开按键。 */
    void stopWalking();

    /** 是否正在走向箱子或正在打开箱子界面。 */
    boolean isRestocking();

    /** 材料不足时按配置顺序去箱子补料。 */
    RestockStatus restock(Block block, int needed);

    /** 背包里是否有适合挖这个方块、且剩余耐久不低于 1/4 的工具。 */
    boolean hasUsableTool(BlockPos pos);

    /** 从箱子补一个适合该方块、耐久超过 1/4 的工具。 */
    RestockStatus restockTool(BlockPos pos);

    /** 寻路挖穿一个方块：自动选工具、瞄准并推进一步，返回方块是否已消失。 */
    boolean breakForPath(BlockPos pos);

    /** 寻路搭桥：在指定位置放一个方块，返回是否已放上。 */
    boolean placeForPath(BlockPos pos);

    /** 背包里是否有可放置的方块材料。 */
    boolean hasPlaceMaterial();

    /** 寻路是否留下了需要恢复的地形改动（搭的桥、挖开的缺口）。 */
    boolean hasTerrainEdits();

    /** 每 tick 推进一步地形恢复；恢复完成后自动清空记录。 */
    void restoreTerrainTick();


    /** 停止一切移动与补料。 */
    void halt();

    boolean creative();

    void message(String text);

    void overlay(String text);
}

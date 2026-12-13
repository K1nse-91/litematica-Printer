package me.aleksilassila.litematica.printer.bedrock.util;

import me.aleksilassila.litematica.printer.bedrock.mixin.MultiPlayerGameModeAccessor;
import me.aleksilassila.litematica.printer.bedrock.mixin_extension.BlockBreakResult;
import me.aleksilassila.litematica.printer.bedrock.mixin_extension.MultiPlayerGameModeExtension;
import me.aleksilassila.litematica.printer.bedrock.task.TaskLookManager;
import me.aleksilassila.litematica.printer.bedrock.task.TaskManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Queue;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.*;
import static net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.*;


@SuppressWarnings("UnusedReturnValue")
@Environment(EnvType.CLIENT)
public class InteractionUtils {
    private static final Queue<BlockPos> blockQueue = new ArrayDeque<>();

    public static boolean isCurrentBreaking() {
        if (!gameVariableIsValid()) return false;
        MultiPlayerGameModeAccessor accessor = (MultiPlayerGameModeAccessor) gameMode;
        return accessor.isDestroying();
    }

    private static int getBlockBreakingProgress() {
        if (!gameVariableIsValid()) return -1;
        MultiPlayerGameModeAccessor accessor = (MultiPlayerGameModeAccessor) gameMode;
        return accessor.getDestroyProgress() > 0.0F ? (int) (accessor.getDestroyProgress() * 10.0F) : -1;
    }

    public static BlockBreakResult updateBlockBreakingProgress(BlockPos pos, Direction direction, boolean localPrediction) {
        return updateBlockBreakingProgress(pos, direction, localPrediction, true);
    }

    /**
     * 缝合改动（2026-11-19 组合拳豁免通道）：跳过每拍包纪律的破坏入口。
     * 破基岩 glitch 依赖组合拳"断电→拆活塞→重摆活塞"在服务器同一 tick 处理（上游原版
     * 即同拍连续发包）。组合拳调用本豁免版；其余路径（回收/清扫/清理）走纪律版。
     */
    public static BlockBreakResult updateBlockBreakingProgressCombo(BlockPos pos, Direction direction, boolean localPrediction) {
        return updateBlockBreakingProgress(pos, direction, localPrediction, false);
    }

    public static BlockBreakResult updateBlockBreakingProgressCombo(BlockPos pos) {
        return updateBlockBreakingProgressCombo(pos, PlayerUtils.getClosestFace(pos), true);
    }

    private static BlockBreakResult updateBlockBreakingProgress(BlockPos pos, Direction direction, boolean localPrediction, boolean obeyDiscipline) {
        if (!gameVariableIsValid() || pos == null || direction == null) return BlockBreakResult.FAILED;
        if (!level.getWorldBorder().isWithinBounds(pos)) {
            return BlockBreakResult.FAILED;
        }
        if (player.blockActionRestricted(level, pos, gameType)) {
            return BlockBreakResult.FAILED;
        }
        if (!PlayerUtils.isWithinBlockInteractionRange(pos, 1F)) {
            return BlockBreakResult.FAILED;
        }
        // 缝合改动（2026-11-14 每拍包纪律）：本拍已发放置包 → 破坏拒绝（一拍只发一种包），
        // 调用方下一步骤/下拍重试；破坏之间无数量限制（清火把/清扫/慢破同为破坏类）
        if (obeyDiscipline && TaskManager.isPacketKindBlocked(false)) {
            return BlockBreakResult.FAILED;
        }
        if (obeyDiscipline) {
            TaskManager.markBreakSent();
        }

        BlockState blockState = level.getBlockState(pos);
        // 创造直接破坏
        if (player.getAbilities().instabuild) {
            NetworkUtils.sendPacket((sequence) -> {
//                if (!blockState.isAir() && localPrediction) {
//                     gameMode.destroyBlock(pos);
//                }
                return new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, pos, direction, sequence);
            });
            return BlockBreakResult.COMPLETED;
        }
        MultiPlayerGameModeExtension extension = (MultiPlayerGameModeExtension) gameMode;
        extension.litematica_printer_bedrock$ensureHasSentCarriedItem();
        MultiPlayerGameModeAccessor accessor = (MultiPlayerGameModeAccessor) gameMode;
        if (accessor.isDestroying() && pos.equals(accessor.getDestroyBlockPos())) {
            if (blockState.isAir()) {
                accessor.setDestroying(false);
                return BlockBreakResult.COMPLETED;
            }
//            float progress = accessor.getDestroyProgress() + blockState.getDestroyProgress(player, level, pos);
            float progress = accessor.getDestroyProgress() + BlockUtils.getDestroyProgress(blockState);
            accessor.setDestroyProgress(progress);
            if (progress >= 1.0F) {
                NetworkUtils.sendPacket((sequence) -> {
                    if (!blockState.isAir() && localPrediction) {
                        // gameMode.destroyBlock(pos);
                    }
                    return new ServerboundPlayerActionPacket(Action.STOP_DESTROY_BLOCK, pos, direction, sequence);
                });
                accessor.setDestroyProgress(-1);
                level.destroyBlockProgress(player.getId(), pos, -1);
                return BlockBreakResult.COMPLETED;
            } else {
                level.destroyBlockProgress(player.getId(), pos, getBlockBreakingProgress());
            }
        } else {
            if (accessor.isDestroying() && !pos.equals(accessor.getDestroyBlockPos())) {
                NetworkUtils.sendPacket(new ServerboundPlayerActionPacket(Action.ABORT_DESTROY_BLOCK, accessor.getDestroyBlockPos(), direction));
                accessor.setDestroying(false);
            }
            float progress = BlockUtils.getDestroyProgress(blockState);
            if (progress >= 1.0F) {
                NetworkUtils.sendPacket((sequence) -> {
//                    if (!blockState.isAir() && localPrediction) {
//                         gameMode.destroyBlock(pos);
//                    }
                    return new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, pos, direction, sequence);
                });
                return BlockBreakResult.COMPLETED;
            }
            // 仅对70%做瞬间破坏, 双位持续破坏比较麻烦，暂时不使用
            if (progress >= 0.7F) {
                NetworkUtils.sendPacket((sequence) -> new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, pos, direction, sequence));
                NetworkUtils.sendPacket((sequence) -> {
//                    if (!blockState.isAir() && localPrediction) {
//                         gameMode.destroyBlock(pos);
//                    }
                    return new ServerboundPlayerActionPacket(Action.STOP_DESTROY_BLOCK, pos, direction, sequence);
                });
                return BlockBreakResult.COMPLETED;
            }
            NetworkUtils.sendPacket((sequence) -> {
                if (!blockState.isAir() && accessor.getDestroyProgress() == 0.0F) {
                    blockState.attack(level, pos, player);
                }
                accessor.setDestroying(true);
                accessor.setDestroyProgress(0);
                accessor.setDestroyBlockPos(pos);
                level.destroyBlockProgress(player.getId(), pos, getBlockBreakingProgress());
                return new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, pos, direction, sequence);
            });
            return BlockBreakResult.IN_PROGRESS;
        }
        return BlockBreakResult.FAILED;
    }

    public static BlockBreakResult updateBlockBreakingProgress(BlockPos pos, Direction direction) {
        return updateBlockBreakingProgress(pos, direction, true);
    }

    public static BlockBreakResult updateBlockBreakingProgress(BlockPos pos, boolean localPrediction) {
        return updateBlockBreakingProgress(pos, PlayerUtils.getClosestFace(pos), localPrediction);
    }

    public static BlockBreakResult updateBlockBreakingProgress(BlockPos pos) {
        return updateBlockBreakingProgress(pos, true);
    }

    /**
     * 缝合改动（L7）：返回交互包是否真正发出——原版为 void，范围外等失败是静默 no-op，
     * 调用方状态不变、每拍重试直到超时。返回 false 时调用方换方案/重找，不再空转。
     */
    public static boolean placement(BlockPos blockPos, Direction facing, @Nullable Item... items) {
        if (!gameVariableIsValid() || blockPos == null || facing == null) {
            return false;
        }
        if (!BlockUtils.isReplaceable(level.getBlockState(blockPos))) {
            return false;
        }
        if (!PlayerUtils.isWithinBlockInteractionRange(blockPos, 0F)) {
            return false;
        }
        // 缝合改动（2026-11-14 每拍包纪律）：放置占用本拍"放置"种类（一拍只发一种包）
        // 与唯一放置槽位（一拍只放一个槽位），同时占用唯一转头配额（转头包随放置同拍发出）。
        // 任一配额被占 → 拒绝，调用方延后整步/换方案
        if (TaskManager.isPacketKindBlocked(true) || TaskManager.isPlaceSlotUsed()
                || TaskLookManager.isLookUsedThisTick()) {
            return false;
        }
        TaskManager.markPlaceSent();
        TaskLookManager.markLookSent();
        if (items != null) {
            InventoryUtils.switchToItem(items);
        }

        TaskLookManager.INSTANCE.sendLookPacket(facing);

        BlockPos hitPos = blockPos.relative(facing.getOpposite());
        Vec3 hitVec3d = Vec3.atCenterOf(hitPos).relative(facing, 0.5F);
        BlockHitResult hitResult = new BlockHitResult(hitVec3d, facing, blockPos, false);
        gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hitResult);
        return true;

//        NetworkUtils.sendPacket((sequence) -> {
//            return new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hitResult, sequence);
//        });
    }

    /** 缝合改动（L7）：同 placement，返回交互包是否真正发出 */
    public static boolean placement2(BlockPos blockPos, Direction facing, @Nullable Item... items) {
        return placement2(blockPos, facing, items, true);
    }

    /**
     * 缝合改动（2026-11-19 组合拳豁免通道）：跳过每拍包纪律的重摆放置入口。
     * 组合拳的"拆活塞+重摆活塞"必须与断电同拍发出（同 tick 竞态即 glitch 本体），
     * 纪律的种类互斥/槽位/转头配额在此不适用。
     */
    public static boolean placement2Combo(BlockPos blockPos, Direction facing, @Nullable Item... items) {
        return placement2(blockPos, facing, items, false);
    }

    private static boolean placement2(BlockPos blockPos, Direction facing, @Nullable Item[] items, boolean obeyDiscipline) {
        if (!gameVariableIsValid() || blockPos == null || facing == null) {
            return false;
        }
        if (!PlayerUtils.isWithinBlockInteractionRange(blockPos, 0F)) {
            return false;
        }
        // 缝合改动（2026-11-14 每拍包纪律）：同 placement——放置种类 + 唯一槽位 + 唯一转头
        if (obeyDiscipline && (TaskManager.isPacketKindBlocked(true) || TaskManager.isPlaceSlotUsed()
                || TaskLookManager.isLookUsedThisTick())) {
            return false;
        }
        if (obeyDiscipline) {
            TaskManager.markPlaceSent();
            TaskLookManager.markLookSent();
        }
        if (items != null) {
            InventoryUtils.switchToItem(items);
        }

        TaskLookManager.INSTANCE.sendLookPacket(facing);

        BlockPos hitPos = blockPos.relative(facing.getOpposite());
        Vec3 hitVec3d = Vec3.atCenterOf(hitPos).relative(facing, 0.5F);
        BlockHitResult hitResult = new BlockHitResult(hitVec3d, facing, blockPos, false);
        NetworkUtils.sendPacket((sequence) -> {
            return new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hitResult, sequence);
        });
        return true;
    }

    public static void placement(BlockPos blockPos, Direction facing) {
        placement(blockPos, facing, (Item) null);
    }
}
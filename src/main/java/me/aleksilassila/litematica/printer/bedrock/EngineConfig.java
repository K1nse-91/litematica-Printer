package me.aleksilassila.litematica.printer.bedrock;

import java.util.IdentityHashMap;
import java.util.List;

import me.aleksilassila.litematica.printer.bedrock.task.TaskRegion;
import me.aleksilassila.litematica.printer.bedrock.util.BlockUtils;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.PinYinSearchUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

public class EngineConfig {
    private static final EngineConfig INSTANCE = new EngineConfig();

    public static EngineConfig getInstance() {
        return INSTANCE;
    }

    public boolean isDisabled() {
        return ConfigUtils.isPrinterEnable() && ConfigUtils.isBedrockMode()
                && Configs.Bedrock.BEDROCK_EXTERNAL_MINER.getBooleanValue();
    }

    /** 快速模式（放置后不等 3 tick）：恒快速，不降速不增加等待（组合拳打空走快速重试） */
    public final boolean fast = true;
    /** 打印机场景禁用"空手右键开关引擎"（原 Config.disableEmptyHandSwitchToggle 反向语义，恒 true） */
    public final boolean disableEmptyHandSwitchToggle = true;
    /** 不搬运楼层黑名单功能，恒空 */
    public final List<Integer> floorsBlacklist = List.of();
    /** 不搬运区域任务功能（ranges 恒空 → TaskManager 的区域扫描惰性失活） */
    public final List<TaskRegion> ranges = List.of();

    private final Direction[] pistonDirections = new Direction[]{Direction.UP, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    public final Direction[] pistonFacings = new Direction[]{Direction.UP, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    public final Direction[] redstoneTorchDirections = new Direction[]{Direction.UP, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    public final Direction[] redstoneTorchFacings = new Direction[]{Direction.UP, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    /** 服务器防误触默认黑名单（与原 Config.getDefaultBlockBlacklistServer 一致） */
    private static final List<String> SERVER_BLACKLIST = List.of(
            "minecraft:barrier",
            "minecraft:command_block",
            "minecraft:chain_command_block",
            "minecraft:repeating_command_block",
            "minecraft:structure_void",
            "minecraft:structure_block",
            "minecraft:jigsaw"
    );

    /** 并行任务数上限（原 Config.limitMax）→ 配置「破基岩-并行任务数」 */
    public int getLimitMax() {
        return Math.max(1, Configs.Bedrock.BEDROCK_LIMIT_MAX.getIntegerValue());
    }

    private static final Direction[] VERTICAL_DIRECTIONS = {Direction.UP, Direction.DOWN};
    private final IdentityHashMap<BlockState, Boolean> verdictCache = new IdentityHashMap<>();
    private List<String> cachedListSnapshot = List.of();
    private boolean cachedLocalServer;

    public Direction[] getPistonDirections() {
        return Configs.Bedrock.BEDROCK_ALLOW_SIDE.getBooleanValue() ? pistonDirections : VERTICAL_DIRECTIONS;
    }

    public int extraConfirmationTicks() {
        Minecraft mc = Minecraft.getInstance();
        if (!Configs.Bedrock.BEDROCK_MULTIPLAYER_ADAPTIVE.getBooleanValue()
                || mc.isLocalServer() || mc.player == null || mc.getConnection() == null) {
            return 0;
        }
        var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        if (info == null) {
            return 0;
        }
        int delayMillis = Math.clamp(info.getLatency(), 0, 1200);
        return (delayMillis + 49) / 50;
    }

    public boolean isAllowState(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        boolean localServer = Minecraft.getInstance().isLocalServer();
        List<String> current = Configs.Bedrock.BEDROCK_BLOCK_LIST.getStrings();
        if (localServer != cachedLocalServer || !current.equals(cachedListSnapshot)) {
            cachedLocalServer = localServer;
            cachedListSnapshot = List.copyOf(current);
            verdictCache.clear();
        }
        return verdictCache.computeIfAbsent(state, blockState -> {
            if (!localServer && SERVER_BLACKLIST.contains(BlockUtils.getKeyString(blockState.getBlock()))) {
                return false;
            }
            return cachedListSnapshot.stream().anyMatch(entry -> PinYinSearchUtils.matchBlockName(entry, blockState));
        });
    }

    /** 楼层黑名单（原 Config.isFloorsBlacklist）：功能不搬运，恒 false */
    public boolean isFloorsBlacklist(BlockPos pos) {
        return false;
    }

}

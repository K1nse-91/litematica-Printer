package me.aleksilassila.litematica.printer.bedrock;

import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.utils.ModUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Objects;

/** Binds the public mod APIs at runtime and releases only a session this printer started. */
public final class ExternalMiner {
    private static @Nullable Bridge adapter;
    private static boolean unavailable;
    private static boolean owned;
    private static boolean originalManualSetting;

    private ExternalMiner() {
    }

    public static boolean start() {
        if (unavailable) {
            return false;
        }
        try {
            if (adapter == null) {
                adapter = findAdapter();
                if (adapter == null) {
                    unavailable = true;
                    return false;
                }
            }
            boolean running = Boolean.TRUE.equals(adapter.running().invoke(adapter.manager()));
            if (owned) {
                if (running) {
                    return true;
                }
                owned = false;
                restoreManualSetting(adapter);
            }
            if (running) {
                return false;
            }

            if (adapter.manualSetting() != null) {
                originalManualSetting = Boolean.TRUE.equals(adapter.manualSetting().invoke(adapter.manager()));
            }
            owned = true;
            if (adapter.setManualSetting() != null) {
                adapter.setManualSetting().invoke(adapter.manager(), false);
                adapter.enable().invoke(adapter.manager(), true, false);
            } else {
                adapter.enable().invoke(adapter.manager());
            }
            if (!Boolean.TRUE.equals(adapter.running().invoke(adapter.manager()))) {
                stop();
                return false;
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            fail(ex);
            return false;
        }
    }

    public static boolean submit(ClientLevel level, BlockPos pos, Block expected) {
        if (!owned || adapter == null) {
            return false;
        }
        try {
            if (adapter.hasTask() != null) {
                if (!Boolean.TRUE.equals(adapter.hasTask().invoke(adapter.manager(), pos))) {
                    adapter.add().invoke(adapter.manager(), pos);
                }
                return Boolean.TRUE.equals(adapter.hasTask().invoke(adapter.manager(), pos));
            }
            Object result = adapter.add().invoke(adapter.manager(), level, pos, expected);
            return adapter.add().getReturnType() == void.class || Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            fail(ex);
            return false;
        }
    }

    public static void stop() {
        if (!owned || adapter == null) {
            return;
        }
        owned = false;
        try {
            try {
                if (adapter.setManualSetting() != null) {
                    adapter.disable().invoke(adapter.manager(), false, false);
                } else {
                    adapter.disable().invoke(adapter.manager());
                }
            } finally {
                try {
                    adapter.clear().invoke(adapter.manager());
                } finally {
                    restoreManualSetting(adapter);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            unavailable = true;
            Reference.LOGGER.warn("Could not stop the external bedrock engine", ex);
        }
    }

    private static void restoreManualSetting(Bridge bridge) throws ReflectiveOperationException {
        if (bridge.setManualSetting() != null) {
            bridge.setManualSetting().invoke(bridge.manager(), originalManualSetting);
        }
    }

    private static void fail(Throwable error) {
        unavailable = true;
        Reference.LOGGER.warn("External bedrock engine API is unavailable", error);
        stop();
    }

    private static @Nullable Bridge findAdapter() {
        if (ModUtils.isLoadMod("blockminer")) {
            try {
                Class<?> mod = Class.forName("me.z7087.blockminer.BlockMinerMod");
                Object manager = mod.getMethod("getTaskManager").invoke(mod.getMethod("getInstance").invoke(null));
                Class<?> type = Objects.requireNonNull(manager).getClass();
                Method clear = type.getDeclaredMethod("clearTasks");
                Method enable = type.getDeclaredMethod("onEnable");
                Method disable = type.getDeclaredMethod("onDisable");
                if (!clear.trySetAccessible() || !enable.trySetAccessible() || !disable.trySetAccessible()) {
                    throw new IllegalAccessException("Block Miner lifecycle methods");
                }
                return new Bridge(manager, type.getMethod("handleAttackBlock", BlockPos.class), clear,
                        type.getMethod("isEnabled"), enable, disable, type.getMethod("isTaskExists", BlockPos.class),
                        null, null);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
                Reference.LOGGER.warn("Unsupported Block Miner API", ex);
            }
        }
        if (ModUtils.isLoadMod("bedrockminer")) {
            try {
                Class<?> type = Class.forName("com.github.bunnyi116.bedrockminer.task.TaskManager");
                Object manager = Objects.requireNonNull(type.getMethod("getInstance").invoke(null));
                Method setRunning = type.getMethod("setRunning", boolean.class, boolean.class);
                return new Bridge(manager, type.getMethod("addBlockTask", ClientLevel.class, BlockPos.class, Block.class),
                        type.getMethod("clearTask"), type.getMethod("isRunning"), setRunning, setRunning, null,
                        type.getMethod("isBedrockMinerFeatureEnable"),
                        type.getMethod("setBedrockMinerFeatureEnable", boolean.class));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
                Reference.LOGGER.warn("Unsupported Bedrock Miner API", ex);
            }
        }
        return null;
    }

    private record Bridge(Object manager, Method add, Method clear, Method running,
                          Method enable, Method disable, @Nullable Method hasTask,
                          @Nullable Method manualSetting, @Nullable Method setManualSetting) {
    }
}

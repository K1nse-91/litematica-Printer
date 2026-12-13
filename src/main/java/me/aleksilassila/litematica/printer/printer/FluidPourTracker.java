package me.aleksilassila.litematica.printer.printer;

import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.tags.FluidTags;

import java.util.HashMap;
import java.util.Map;

/** Client-thread, per-world fluid reservations. No registry/component access at class initialization. */
public final class FluidPourTracker {
    private record Pending(Item bucket, long deadline) {}
    private static final Map<Long, Pending> pending = new HashMap<>();
    private static ClientLevel world;
    private static long lastSurvivalPourTick = Long.MIN_VALUE;

    private FluidPourTracker() {}

    public static boolean isBucket(Item item) {
        return item == Items.WATER_BUCKET || item == Items.LAVA_BUCKET;
    }

    private static void bind(ClientLevel level) {
        if (world != level) {
            clear();
            world = level;
        }
    }

    public static boolean confirmed(ClientLevel level, BlockPos pos, Item bucket) {
        var state = level.getBlockState(pos);
        if (bucket == Items.WATER_BUCKET && state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) return true;
        var fluid = state.getFluidState();
        return fluid.isSource() && fluid.is(bucket == Items.WATER_BUCKET ? FluidTags.WATER : FluidTags.LAVA);
    }

    public static boolean isLocked(ClientLevel level, BlockPos pos) {
        if (level == null) return false;
        bind(level);
        Pending pour = pending.get(pos.asLong());
        if (pour == null) return false;
        if (level.getGameTime() >= pour.deadline() || confirmed(level, pos, pour.bucket())) {
            pending.remove(pos.asLong());
            return false;
        }
        return true;
    }

    public static boolean sentThisTick(ClientLevel level) {
        if (level == null) return false;
        bind(level);
        return lastSurvivalPourTick == level.getGameTime();
    }

    public static void onSent(ClientLevel level, BlockPos pos, Item bucket, boolean survival, int latencyMs) {
        bind(level);
        long window = Math.max(Math.max(40L, ConfigUtils.getPlaceCooldown()), 2L * ((Math.max(0, latencyMs) + 49L) / 50L) + 20L);
        pending.put(pos.asLong(), new Pending(bucket, level.getGameTime() + window));
        if (survival) lastSurvivalPourTick = level.getGameTime();
    }

    public static void tick(ClientLevel level, boolean printing) {
        if (level == null) {clear();return;}
        bind(level);
        if (!printing) {
            clear();
            return;
        }
        pending.entrySet().removeIf(e -> level.getGameTime() >= e.getValue().deadline()
                || confirmed(level, BlockPos.of(e.getKey()), e.getValue().bucket()));
    }

    public static void clear() {
        pending.clear();
        world = null;
        lastSurvivalPourTick = Long.MIN_VALUE;
    }
}

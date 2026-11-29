package me.K1nse_.litematica.printer.printer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

final class QueuedClick {
    final BlockPos target;
    final Direction side;
    Vec3 hitModifier;
    final boolean useShift;
    boolean useProtocol;
    final int repeatCount;
    /** 是否走原版本地预测放置(false = 纯发包，仅打印模式的「纯发包放置」会置 false)。 */
    final boolean localPrediction;
    /** true = 走物品右键使用（ServerboundUseItemPacket，供水桶/岩浆桶等流体使用）。 */
    final boolean useItem;
    final float useItemYaw;
    final float useItemPitch;
    @Nullable
    final Vec3 queuedPlayerPosition;
    final long queuedTick;
    @Nullable
    Item[] expectedItems;

    QueuedClick(@NotNull BlockPos target, @NotNull Direction side, @NotNull Vec3 hitModifier, boolean useShift, int repeatCount) {
        this(target, side, hitModifier, useShift, repeatCount, true);
    }

    QueuedClick(@NotNull BlockPos target, @NotNull Direction side, @NotNull Vec3 hitModifier, boolean useShift, int repeatCount, boolean localPrediction) {
        this(target, side, hitModifier, useShift, repeatCount, localPrediction, false, 0.0F, 0.0F);
    }

    QueuedClick(@NotNull BlockPos target, float useItemYaw, float useItemPitch, boolean localPrediction) {
        this(target, Direction.UP, Vec3.ZERO, false, 1, localPrediction, true, useItemYaw, useItemPitch);
    }

    private QueuedClick(@NotNull BlockPos target, @NotNull Direction side, @NotNull Vec3 hitModifier, boolean useShift, int repeatCount, boolean localPrediction, boolean useItem, float useItemYaw, float useItemPitch) {
        this.target = target;
        this.side = side;
        this.hitModifier = hitModifier;
        this.useShift = useShift;
        this.repeatCount = Math.max(1, repeatCount);
        this.localPrediction = localPrediction;
        this.useItem = useItem;
        this.useItemYaw = useItemYaw;
        this.useItemPitch = useItemPitch;
        Minecraft client = Minecraft.getInstance();
        this.queuedPlayerPosition = client.player == null ? null : client.player.position();
        this.queuedTick = client.level == null ? Long.MIN_VALUE : client.level.getGameTime();
    }

    void useProtocolHit(Vec3 hitModifier) {
        this.hitModifier = hitModifier;
        this.useProtocol = true;
    }

    void expectItems(@Nullable Item[] expectedItems) {
        this.expectedItems = expectedItems == null ? null : expectedItems.clone();
    }
}

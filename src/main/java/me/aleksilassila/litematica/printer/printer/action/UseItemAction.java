package me.aleksilassila.litematica.printer.printer.action;

import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.PlayerLook;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 通过 ServerboundUseItemPacket + 精确视角触发的物品右键动作（如水桶、岩浆桶）。
 */
public class UseItemAction extends Action {
    private final Direction validSide;
    private final Item bucket;

    public UseItemAction(Item item, PlayerLook look, Direction validSide) {
        this.bucket = item;
        this.setItem(item);
        this.playerLook = look;
        this.validSide = validSide;
        this.setShift(false);
        this.setRestoreLookAfterAction(true);
        this.setCooldownTicksOverride(Math.max(40, ConfigUtils.getPlaceCooldown()));
    }

    @Override
    public @Nullable Direction getValidSide(ClientLevel world, BlockPos pos) {
        return this.validSide;
    }

    @Override
    public Action queueAction(@NotNull BlockPos blockPos, @NotNull Direction side, boolean useShift, @NotNull LocalPlayer player, @Nullable Item[] expectedItems) {
        ActionManager.INSTANCE.queueUseItem(
                blockPos,
                this.playerLook.yaw(),
                this.playerLook.pitch(),
                new Item[]{this.bucket},
                this.actionSource
        );
        return this;
    }

    /** 生存模式的两种发送路径都在倒桶后结束本 tick，实际发送层另有统一节流。 */
    public boolean shouldStopTickAfterSend(@Nullable LocalPlayer player) {
        return player != null && !player.getAbilities().instabuild;
    }
}

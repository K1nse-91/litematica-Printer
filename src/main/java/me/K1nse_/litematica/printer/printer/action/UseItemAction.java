package me.K1nse_.litematica.printer.printer.action;

import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.printer.ActionManager;
import me.K1nse_.litematica.printer.printer.PlayerLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 通过 {@code ServerboundUseItemPacket} + 精确视角触发的物品右键动作（如水桶、岩浆桶）。
 */
public class UseItemAction extends Action {
    private final Direction validSide;

    public UseItemAction(Item item, PlayerLook look, Direction validSide) {
        this.setItem(item);
        this.playerLook = look;
        this.validSide = validSide;
        this.setShift(false);
        this.setCooldownTicksOverride(Math.max(4, me.K1nse_.litematica.printer.utils.ConfigUtils.getPlaceCooldown()));
    }

    @Override
    public @Nullable Direction getValidSide(ClientLevel world, BlockPos pos) {
        return this.validSide;
    }

    @Override
    public Action queueAction(@NotNull BlockPos blockPos, @NotNull Direction side, boolean useShift, @NotNull LocalPlayer player, @Nullable Item[] expectedItems) {
        boolean localPrediction = !Configs.Print.PRINT_USE_PACKET.getBooleanValue();
        ActionManager.INSTANCE.queueUseItem(blockPos, this.playerLook.getYaw(), this.playerLook.getPitch(), expectedItems, localPrediction);
        return this;
    }

    /** 生存纯发包模式下，单 tick 至多发一次倒桶包，避免未回包前连点同一格/空桶。 */
    public boolean shouldStopTickAfterSend(LocalPlayer player) {
        return player != null && !player.getAbilities().instabuild && Configs.Print.PRINT_USE_PACKET.getBooleanValue();
    }
}

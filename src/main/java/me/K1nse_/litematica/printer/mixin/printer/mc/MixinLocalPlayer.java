package me.K1nse_.litematica.printer.mixin.printer.mc;

import com.mojang.authlib.GameProfile;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.handler.ClientPlayerTickManager;
import me.K1nse_.litematica.printer.utils.CooldownUtils;
import me.K1nse_.litematica.printer.printer.zxy.inventory.InventoryUtils;
import me.K1nse_.litematica.printer.utils.InteractionUtils;
import me.K1nse_.litematica.printer.utils.UpdateCheckerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@Mixin(LocalPlayer.class)
public class MixinLocalPlayer extends AbstractClientPlayer {
    @Final
    @Shadow
    public ClientPacketListener connection;

    @Final
    @Shadow
    protected Minecraft minecraft;

    @Unique
    private boolean updateChecked;
    @Unique
    private boolean litematica_printer$runtimeResetDone;

    //#if MC == 11902
    //$$ public MixinLocalPlayer(ClientLevel world, GameProfile profile, @Nullable PlayerPublicKey publicKey) {
    //$$    super(world, profile, publicKey);
    //$$ }
    //#else
    public MixinLocalPlayer(ClientLevel world, GameProfile profile) {
        super(world, profile);
    }
    //#endif

    @Inject(at = @At("HEAD"), method = "resetPos")
    public void init(CallbackInfo ci) {
        if (!this.litematica_printer$runtimeResetDone) {
            ClientPlayerTickManager.resetRuntime("local_player_init");
            this.litematica_printer$runtimeResetDone = true;
        }
        if (Configs.Core.UPDATE_CHECK.getBooleanValue() && !updateChecked) {
            CompletableFuture.runAsync(UpdateCheckerUtils::checkForUpdates);
        }
        updateChecked = true;
    }

    @Inject(at = @At("HEAD"), method = "tick")
    public void tick(CallbackInfo ci) {
        CooldownUtils.INSTANCE.tick();
        InventoryUtils.tick();
        InteractionUtils.INSTANCE.preprocess();
        InteractionUtils.INSTANCE.onTick();
        ClientPlayerTickManager.tick();
    }

    @Inject(method = "openTextEdit", at = @At("HEAD"), cancellable = true)
    //#if MC >= 260300
    //$$ public void openTextEdit(SignBlockEntity sign, net.minecraft.world.level.block.entity.SignTextSlot slot, CallbackInfo ci) {
    //$$     openEditSignScreen(sign, slot == net.minecraft.world.level.block.entity.SignTextSlot.FRONT, ci);
    //$$ }
    //#elseif MC > 11904
    public void openTextEdit(SignBlockEntity sign, boolean front, CallbackInfo ci) {
        openEditSignScreen(sign, front, ci);
    }
    //#else
    //$$ public void openTextEdit(SignBlockEntity sign, CallbackInfo ci) {
    //$$    openEditSignScreen(sign, false, ci);
    //$$ }
    //#endif

    @Unique
    public void openEditSignScreen(SignBlockEntity sign, boolean front, CallbackInfo ci) {
        getTargetSignEntity(sign).ifPresent(signBlockEntity ->
        {
            //#if MC > 11904
            //#if MC >= 260300
            //$$ var signText = signBlockEntity.getText(front
            //$$         ? net.minecraft.world.level.block.entity.SignTextSlot.FRONT
            //$$         : net.minecraft.world.level.block.entity.SignTextSlot.BACK);
            //$$ var signMessages = signText.getMessages(false);
            //$$ String line1 = signMessages.get(0).getString();
            //$$ String line2 = signMessages.get(1).getString();
            //$$ String line3 = signMessages.get(2).getString();
            //$$ String line4 = signMessages.get(3).getString();
            //#else
            var signText = signBlockEntity.getText(front);
            String line1 = signText.getMessage(0, false).getString();
            String line2 = signText.getMessage(1, false).getString();
            String line3 = signText.getMessage(2, false).getString();
            String line4 = signText.getMessage(3, false).getString();
            //#endif
            //#if MC >= 260300
            //$$ ServerboundSignUpdatePacket packet = new ServerboundSignUpdatePacket(sign.getBlockPos(),
            //$$         java.util.List.of(line1, line2, line3, line4),
            //$$         front ? net.minecraft.world.level.block.entity.SignTextSlot.FRONT
            //$$                 : net.minecraft.world.level.block.entity.SignTextSlot.BACK);
            //#else
            ServerboundSignUpdatePacket packet = new ServerboundSignUpdatePacket(sign.getBlockPos(),
                    front,
                    line1,
                    line2,
                    line3,
                    line4
            );
            //#endif
            //#else
            //$$ String line1 = signBlockEntity.getMessage(0, false).getString();
            //$$ String line2 = signBlockEntity.getMessage(1, false).getString();
            //$$ String line3 = signBlockEntity.getMessage(2, false).getString();
            //$$ String line4 = signBlockEntity.getMessage(3, false).getString();
            //$$ ServerboundSignUpdatePacket packet = new ServerboundSignUpdatePacket(sign.getBlockPos(), line1, line2, line3, line4);
            //#endif
            this.connection.send(packet);
            ci.cancel();
        });
    }

    @Unique
    private Optional<SignBlockEntity> getTargetSignEntity(SignBlockEntity sign) {
        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (sign.getLevel() == null || worldSchematic == null) {
            return Optional.empty();
        }
        BlockEntity targetBlockEntity = worldSchematic.getBlockEntity(sign.getBlockPos());
        if (targetBlockEntity instanceof SignBlockEntity targetSignEntity) {
            return Optional.of(targetSignEntity);
        }
        return Optional.empty();
    }
}

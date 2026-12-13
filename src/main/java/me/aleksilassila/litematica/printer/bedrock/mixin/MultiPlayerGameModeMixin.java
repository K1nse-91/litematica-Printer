package me.aleksilassila.litematica.printer.bedrock.mixin;

import me.aleksilassila.litematica.printer.bedrock.BedrockEngine;
import me.aleksilassila.litematica.printer.bedrock.EngineConfig;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.bedrock.mixin_extension.MultiPlayerGameModeExtension;
import me.aleksilassila.litematica.printer.bedrock.task.TaskManager;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.level;

@Mixin(value = MultiPlayerGameMode.class, priority = 1010)
public abstract class MultiPlayerGameModeMixin implements MultiPlayerGameModeExtension {

    @Shadow
    @Final
    public abstract void ensureHasSentCarriedItem();

    @Override
    public void litematica_printer_bedrock$ensureHasSentCarriedItem() {
        this.ensureHasSentCarriedItem();
    }

    @Unique
    private int interactBlockCooldown = 0;

    @Inject(at = @At(value = "HEAD"), method = "startDestroyBlock")
    private void attackBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (level == null || pos == null || direction == null || !BedrockEngine.gameVariableIsValid()) return;
        if (ActionManager.INSTANCE.isPrinterInteractionActive()
                || !TaskManager.getInstance().isBedrockMinerFeatureEnable()) return;
        if (TaskManager.getInstance().isRunning()) {
            BlockState blockState = level.getBlockState(pos);
            Block block = blockState.getBlock();
            if (TaskManager.getInstance().isBedrockMinerFeatureEnable()) {
                TaskManager.getInstance().addBlockTask(level, pos, block);
            }
        }
    }

    @Inject(at = @At(value = "HEAD"), method = "useItemOn")
    private void interactBlock(LocalPlayer player, InteractionHand hand, BlockHitResult blockHit, CallbackInfoReturnable<InteractionResult> cir) {
        if (level == null || player == null || hand == null || blockHit == null || BedrockEngine.player == null
                || player != BedrockEngine.player || !BedrockEngine.gameVariableIsValid()) return;
        // Printer placements must never toggle the embedded miner's empty-hand feature.
        if (ActionManager.INSTANCE.isPrinterInteractionActive()
                || !TaskManager.getInstance().isBedrockMinerFeatureEnable()) return;
        BlockPos blockPos = blockHit.getBlockPos();
        if (blockPos == null) return;
        BlockState blockState = level.getBlockState(blockPos);
        Block block = blockState.getBlock();
        if (interactBlockCooldown > 0) {
            interactBlockCooldown--;
            return;
        }
        interactBlockCooldown = 1;
        if (TaskManager.getInstance().isBedrockMinerFeatureEnable() && BedrockEngine.player.getMainHandItem().isEmpty() && !EngineConfig.getInstance().disableEmptyHandSwitchToggle) {
            TaskManager.getInstance().switchToggle(block);
        }
    }

}

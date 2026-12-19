package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.gui.IslandTouch;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class IslandMouseMixin {
    // Observe sub-frame excursions too: moving out and back before release is still a drag.
    @Inject(method="onMove(JDDDD)V",at=@At("TAIL"))
    private void printer$islandMove(CallbackInfo ci){
        if(IslandTouch.pressed())IslandTouch.poll(System.nanoTime());
    }

    @Inject(method="onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V",at=@At("HEAD"))
    private void printer$islandClick(long handle,MouseButtonInfo event,int action,CallbackInfo ci){
        if(action!=0 && action!=1)return;
        int button=event.input();
        if(button!=InputConstants.MOUSE_BUTTON_LEFT && button!=InputConstants.MOUSE_BUTTON_RIGHT)return;
        var mc=Minecraft.getInstance();
        var w=mc.getWindow();
        if(handle==0 || handle==w.handle())
            IslandTouch.button(mc.mouseHandler.getScaledXPos(w),mc.mouseHandler.getScaledYPos(w),
                    action==1,button==InputConstants.MOUSE_BUTTON_RIGHT,event.hasShiftDown());
    }
}

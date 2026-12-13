package me.aleksilassila.litematica.printer.mixin;

import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.utils.EatUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MixinMinecraftManualUse {

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void preserveManualAnvilScreens(CallbackInfo ci) {
        // 暴饮暴食：进食期间 keyUse 是模拟按下的，食物被吃掉那一 tick 使用状态消失、
        // 按键仍按下，vanilla 会立刻走 startUseItem（先方块交互再物品使用、主手→副手），
        // 造成"吃完顺手打开瞄准的容器 / 把副手物品用了一次"。进食会话期间整段拦下。
        if (EatUtils.isEating()) {
            ci.cancel();
            return;
        }
        // 快捷潜影盒取货窗口期同样整段拦下：手空+右键按着时（典型：手动长按右键吃东西
        // 吃到最后一口触发补货），vanilla 每拍都会跑 useItemOn → useWithoutItem，准星指着
        // 箱子/门等容器会直接把它开开，把服务端 currentMenu 从潜影盒顶掉——掏货点击包
        // 带的是潜影盒 syncId，全部被静默拒收，而客户端本地预测照常把货搬进背包，
        // 取出来的就是幽灵物品（吃得着放不下，服务端手里没有）。窗口随取货结束自动
        // 解除，原版右键立刻恢复（吃的话就是无缝接着吃）；打印机自己的放置走
        // useItemOn 直调不经 startUseItem，不受影响。
        if (me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                .isQuickShulkerWindowActive()) {
            ci.cancel();
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client.level != null
                && client.hitResult instanceof BlockHitResult blockHit
                && client.level.getBlockState(blockHit.getBlockPos()).getBlock() instanceof AnvilBlock) {
            ActionManager.INSTANCE.prioritizeManualAnvilScreen();
        }
    }
}
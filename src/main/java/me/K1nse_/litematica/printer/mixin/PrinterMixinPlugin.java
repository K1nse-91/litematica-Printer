package me.K1nse_.litematica.printer.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 过滤仅适用于 MC 26.1+ 的 Mixin，避免在 1.21.11 启动阶段加载空壳或缺失目标类而崩溃。
 */
public final class PrinterMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        //#if MC >= 260100
        return true;
        //#else
        //$$ return !mixinClassName.startsWith("me.K1nse_.litematica.printer.mixin.containerscan.")
        //$$         && !mixinClassName.equals("me.K1nse_.litematica.printer.mixin.printer.mc.MixinDebugRenderer")
        //$$         && !mixinClassName.equals("me.K1nse_.litematica.printer.mixin.printer.mc.MixinKeyboardInput")
        //$$         && !mixinClassName.equals("me.K1nse_.litematica.printer.mixin.printer.mc.MixinLocalPlayerGo")
        //$$         && !mixinClassName.equals("me.K1nse_.litematica.printer.mixin.printer.mods.MixinMiniHudServuxEntitiesHandler");
        //#endif
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}

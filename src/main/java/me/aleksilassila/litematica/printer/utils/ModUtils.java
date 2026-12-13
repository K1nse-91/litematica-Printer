package me.aleksilassila.litematica.printer.utils;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

public class ModUtils {
    // 阻止 UI 显示 如果此时已经在 UI 中 请设置为 2 因为关闭 UI 也会调用一次
    public static int closeScreen = 0;

    public static boolean isLoadMod(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    public static boolean isCloudStoreLoaded() {
        return isLoadMod("cloudstore");
    }

    public static boolean isTweakerooLoaded() {
        return isLoadMod("tweakeroo");
    }

    /** Loaded only when a gameplay tool operation actually needs Tweakeroo. */
    private static final class TweakerooCompat {
        private static @Nullable Object tweakToolSwitchEnum;
        private static @Nullable Object tweakSwapAlmostBrokenToolsEnum;
        private static @Nullable Object disableBlockBreakCooldownConfig;
        private static @Nullable Object itemSwapDurabilityThresholdConfig;
        private static @Nullable Method trySwitchToEffectiveToolMethod;
        private static @Nullable Method trySwapCurrentToolIfNearlyBrokenMethod;
        private static @Nullable Method getBooleanValueMethod;
        private static @Nullable Method getIntegerValueMethod;

        static {
            if (FabricLoader.getInstance().isModLoaded("tweakeroo")) {
                try {
                    Class<?> featureToggleClass = Class.forName("fi.dy.masa.tweakeroo.config.FeatureToggle");
                    tweakToolSwitchEnum = featureToggleClass.getField("TWEAK_TOOL_SWITCH").get(null);
                    tweakSwapAlmostBrokenToolsEnum = featureToggleClass.getField("TWEAK_SWAP_ALMOST_BROKEN_TOOLS").get(null);

                    Class<?> disableConfigsClass = Class.forName("fi.dy.masa.tweakeroo.config.Configs$Disable");
                    disableBlockBreakCooldownConfig = disableConfigsClass.getField("DISABLE_BLOCK_BREAK_COOLDOWN").get(null);

                    Class<?> genericConfigsClass = Class.forName("fi.dy.masa.tweakeroo.config.Configs$Generic");
                    itemSwapDurabilityThresholdConfig = genericConfigsClass.getField("ITEM_SWAP_DURABILITY_THRESHOLD").get(null);

                    Class<?> iConfigBooleanClass = Class.forName("fi.dy.masa.malilib.config.IConfigBoolean");
                    getBooleanValueMethod = iConfigBooleanClass.getDeclaredMethod("getBooleanValue");
                    getIntegerValueMethod = itemSwapDurabilityThresholdConfig.getClass().getMethod("getIntegerValue");

                    Class<?> inventoryUtilsClass = Class.forName("fi.dy.masa.tweakeroo.util.InventoryUtils");
                    trySwitchToEffectiveToolMethod = inventoryUtilsClass.getDeclaredMethod("trySwitchToEffectiveTool", BlockPos.class);
                    trySwapCurrentToolIfNearlyBrokenMethod = inventoryUtilsClass.getDeclaredMethod("trySwapCurrentToolIfNearlyBroken");

                } catch (Exception e) {
                    tweakToolSwitchEnum = null;
                    tweakSwapAlmostBrokenToolsEnum = null;
                    disableBlockBreakCooldownConfig = null;
                    itemSwapDurabilityThresholdConfig = null;
                    trySwitchToEffectiveToolMethod = null;
                    trySwapCurrentToolIfNearlyBrokenMethod = null;
                    getBooleanValueMethod = null;
                    getIntegerValueMethod = null;
                    e.printStackTrace();
                }
            }
        }
    }

    /**
     * 检查 Tweakeroo 的 TWEAK_TOOL_SWITCH 选项是否启用。
     * @return 如果 Tweakeroo 存在且选项启用，则返回 true，否则返回 false。
     */
    public static boolean isToolSwitchEnabled() {
        if (TweakerooCompat.getBooleanValueMethod == null || TweakerooCompat.tweakToolSwitchEnum == null) {
            return false;
        }
        try {
            return (boolean) TweakerooCompat.getBooleanValueMethod.invoke(TweakerooCompat.tweakToolSwitchEnum);
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    public static boolean isDisableBlockBreakCooldownEnabled() {
        if (TweakerooCompat.getBooleanValueMethod == null || TweakerooCompat.disableBlockBreakCooldownConfig == null) {
            return false;
        }
        try {
            return (boolean) TweakerooCompat.getBooleanValueMethod.invoke(TweakerooCompat.disableBlockBreakCooldownConfig);
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    public static boolean isSwapAlmostBrokenToolsEnabled() {
        if (TweakerooCompat.getBooleanValueMethod == null || TweakerooCompat.tweakSwapAlmostBrokenToolsEnum == null) {
            return false;
        }
        try {
            return (boolean) TweakerooCompat.getBooleanValueMethod.invoke(TweakerooCompat.tweakSwapAlmostBrokenToolsEnum);
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    /**
     * 调用 Tweakeroo 的 InventoryUtils.trySwitchToEffectiveTool(BlockPos pos) 静态方法。
     * 只有在 Tweakeroo 存在且方法被成功加载时才执行。
     * @param pos 要挖掘的方块位置
     */
    public static void trySwitchToEffectiveTool(BlockPos pos) {
        if (TweakerooCompat.trySwitchToEffectiveToolMethod == null) {
            return;
        }
        try {
            TweakerooCompat.trySwitchToEffectiveToolMethod.invoke(null, pos);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void trySwapCurrentToolIfNearlyBroken() {
        if (TweakerooCompat.trySwapCurrentToolIfNearlyBrokenMethod == null) {
            return;
        }
        try {
            TweakerooCompat.trySwapCurrentToolIfNearlyBrokenMethod.invoke(null);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static boolean isToolTooDamagedForBreaking(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem() || !isSwapAlmostBrokenToolsEnabled()) {
            return false;
        }
        int remainingDurability = stack.getMaxDamage() - stack.getDamageValue();
        return remainingDurability <= getMinDurability(stack);
    }

    public static int getSafeBreakBudget(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem() || !isSwapAlmostBrokenToolsEnabled()) {
            return Integer.MAX_VALUE;
        }
        int remainingDurability = stack.getMaxDamage() - stack.getDamageValue();
        return Math.max(0, remainingDurability - getMinDurability(stack));
    }

    private static int getMinDurability(ItemStack stack) {
        int threshold = getItemSwapDurabilityThreshold();
        int maxDamage = stack.getMaxDamage();
        if (maxDamage <= 100 && threshold <= 20 && (double) threshold / (double) maxDamage > 0.08D) {
            threshold = (int) Math.ceil((double) maxDamage * 0.08D);
        }
        return threshold;
    }

    private static int getItemSwapDurabilityThreshold() {
        if (TweakerooCompat.getIntegerValueMethod == null || TweakerooCompat.itemSwapDurabilityThresholdConfig == null) {
            return 5;
        }
        try {
            return (int) TweakerooCompat.getIntegerValueMethod.invoke(TweakerooCompat.itemSwapDurabilityThresholdConfig);
        } catch (Exception e) {
            e.printStackTrace();
            return 5;
        }
    }

}

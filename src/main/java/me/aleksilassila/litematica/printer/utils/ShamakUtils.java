package me.aleksilassila.litematica.printer.utils;

import me.aleksilassila.litematica.printer.config.Configs;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
//#if MC > 12004
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
//#else
//$$ import net.minecraft.world.item.enchantment.Enchantment;
//$$ import net.minecraft.world.item.enchantment.EnchantmentHelper;
//#endif

import java.util.List;
import java.util.Optional;

/**
 * 纱幕（momo:shamak）：手持带该附魔的工具时，列表内方块的客户端破坏时间视为0。
 * 开关、附魔判定、归属校验、列表匹配的共用入口。
 */
public final class ShamakUtils {
    // 纱幕：服务器插件侧秒破附魔（客户端不认识该附魔，破坏时间由本 mod 归零）
    public static final String SHAMAK_ENCHANT_ID = "momo:shamak";

    private ShamakUtils() {
    }

    /** 纱幕-开关：是否启用纱幕 */
    public static boolean isEnabled() {
        return Configs.Break.BREAK_INSTANT_MINE.getBooleanValue();
    }

    /** 主手物品是否带 momo:shamak 附魔（含归属校验；Tweakeroo 自动切换工具切到主手后即自动生效） */
    public static boolean hasShamakEnchant(LocalPlayer player) {
        if (player == null) {
            return false;
        }
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return false;
        }
        // 纱幕-工具限制：必须是镐子（minecraft:pickaxes 物品标签）上的纱幕附魔才生效
        if (!stack.is(ItemTags.PICKAXES)) {
            return false;
        }
        // 归属校验：工具带有 momo:owner 标签时，仅归属玩家本人可触发纱幕
        if (!shamakOwnerAllowed(stack, player)) {
            return false;
        }
        //#if MC > 12108
        for (Holder<Enchantment> holder : stack.getEnchantments().keySet()) {
            Optional<ResourceKey<Enchantment>> enchantmentKey = holder.unwrapKey();
            if (enchantmentKey.isPresent() && SHAMAK_ENCHANT_ID.equals(enchantmentKey.get().identifier().toString())) {
                return true;
            }
        }
        return false;
        //#elseif MC > 12004
        //$$ for (Holder<Enchantment> holder : stack.getEnchantments().keySet()) {
        //$$     Optional<ResourceKey<Enchantment>> enchantmentKey = holder.unwrapKey();
        //$$     if (enchantmentKey.isPresent() && SHAMAK_ENCHANT_ID.equals(enchantmentKey.get().location().toString())) {
        //$$         return true;
        //$$     }
        //$$ }
        //$$ return false;
        //#else
        //$$ Map<Enchantment, Integer> enchantments = EnchantmentHelper.getEnchantments(stack);
        //$$ for (Enchantment enchantment : enchantments.keySet()) {
        //$$ //#if MC > 11902
        //$$     String id = net.minecraft.core.registries.BuiltInRegistries.ENCHANTMENT.getKey(enchantment).toString();
        //$$ //#else
        //$$     String id = net.minecraft.core.Registry.ENCHANTMENT.getKey(enchantment).toString();
        //$$ //#endif
        //$$     if (SHAMAK_ENCHANT_ID.equals(id)) {
        //$$         return true;
        //$$     }
        //$$ }
        //$$ return false;
        //#endif
    }

    /**
     * 纱幕-归属校验：PublicBukkitValues 内没有 momo:owner 标签 = 任何人可用；
     * 有 momo:owner 标签 = 仅 UUID 匹配的玩家可用（UUID 不匹配时兼容 momo:owner_name 名字匹配）。
     */
    //#if MC > 12108
    private static boolean shamakOwnerAllowed(ItemStack stack, LocalPlayer player) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) {
            return true;
        }
        net.minecraft.nbt.CompoundTag tag = customData.copyTag();
        if (!tag.contains("PublicBukkitValues")) {
            return true;
        }
        net.minecraft.nbt.CompoundTag bukkitValues = tag.getCompoundOrEmpty("PublicBukkitValues");
        if (!bukkitValues.contains("momo:owner")) {
            return true;
        }
        if (player.getStringUUID().equals(bukkitValues.getStringOr("momo:owner", ""))) {
            return true;
        }
        String ownerName = bukkitValues.getStringOr("momo:owner_name", "");
        return !ownerName.isEmpty() && ownerName.equals(player.getName().getString());
    }
    //#elseif MC > 12004
    //$$ private static boolean shamakOwnerAllowed(ItemStack stack, LocalPlayer player) {
    //$$     CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
    //$$     if (customData == null) {
    //$$         return true;
    //$$     }
    //$$     net.minecraft.nbt.CompoundTag tag = customData.copyTag();
    //$$     if (!tag.contains("PublicBukkitValues")) {
    //$$         return true;
    //$$     }
    //$$     net.minecraft.nbt.CompoundTag bukkitValues = tag.getCompound("PublicBukkitValues");
    //$$     if (!bukkitValues.contains("momo:owner")) {
    //$$         return true;
    //$$     }
    //$$     if (player.getStringUUID().equals(bukkitValues.getString("momo:owner"))) {
    //$$         return true;
    //$$     }
    //$$     String ownerName = bukkitValues.getString("momo:owner_name");
    //$$     return !ownerName.isEmpty() && ownerName.equals(player.getName().getString());
    //$$ }
    //#else
    //$$ private static boolean shamakOwnerAllowed(ItemStack stack, LocalPlayer player) {
    //$$     if (player == null) {
    //$$         return false;
    //$$     }
    //$$     net.minecraft.nbt.CompoundTag tag = stack.getTag();
    //$$     if (tag == null || !tag.contains("PublicBukkitValues")) {
    //$$         return true;
    //$$     }
    //$$     net.minecraft.nbt.CompoundTag bukkitValues = tag.getCompound("PublicBukkitValues");
    //$$     if (!bukkitValues.contains("momo:owner")) {
    //$$         return true;
    //$$     }
    //$$     if (player.getStringUUID().equals(bukkitValues.getString("momo:owner"))) {
    //$$         return true;
    //$$     }
    //$$     String ownerName = bukkitValues.getString("momo:owner_name");
    //$$     return !ownerName.isEmpty() && ownerName.equals(player.getName().getString());
    //$$ }
    //#endif

    /** 纱幕-列表：方块是否在纱幕列表内（列表为空视为全放行） */
    public static boolean matchesVeilList(BlockState state) {
        List<String> veilList = Configs.Break.BREAK_INSTANT_MINE_LIST.getStrings();
        if (veilList.isEmpty()) {
            return true;
        }
        return veilList.stream().anyMatch(s -> PinYinSearchUtils.matchName(s, state));
    }

    /** 纱幕总判定：开关开启 + 手持附魔工具 + 目标方块在列表内 */
    public static boolean isInstantMineTarget(LocalPlayer player, BlockState state) {
        return isEnabled() && hasShamakEnchant(player) && matchesVeilList(state);
    }
}

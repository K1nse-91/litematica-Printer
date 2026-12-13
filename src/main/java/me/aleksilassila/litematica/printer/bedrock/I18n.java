/*
 * 缝合自 bunnyi116/fabric-bedrock-miner（原类：com.github.bunnyi116.bedrockminer.I18n）。
 * 翻译键保持 "bedrockminer.*" 原名，条目已并入本项目语言文件（assets/litematica-printer/lang/*.json）。
 */
package me.aleksilassila.litematica.printer.bedrock;

import net.minecraft.network.chat.Component;

public class I18n {
    // 模组开关
    public static final Component TOGGLE_ON = Component.translatable("bedrockminer.toggle.on");
    public static final Component TOGGLE_OFF = Component.translatable("bedrockminer.toggle.off");
    // 调试开关
    public static final Component DEBUG_ON = Component.translatable("bedrockminer.debug.on");
    public static final Component DEBUG_OFF = Component.translatable("bedrockminer.debug.off");

    public static final Component WARN_MULTIPLAYER = Component.translatable("bedrockminer.warn.multiplayer");
    public static final Component FAIL_MISSING_SURVIVAL = Component.translatable("bedrockminer.fail.missing.survival");
    public static final Component FAIL_MISSING_PISTON = Component.translatable("bedrockminer.fail.missing.piston");
    public static final Component FAIL_MISSING_REDSTONETORCH = Component.translatable("bedrockminer.fail.missing.redstonetorch");
    public static final Component FAIL_MISSING_SLIME = Component.translatable("bedrockminer.fail.missing.slime");
    public static final Component FAIL_MISSING_INSTANTMINE = Component.translatable("bedrockminer.fail.missing.instantmine");
    public static final Component FAIL_MISSING_PREFIX = Component.translatable("bedrockminer.fail.missing.prefix");
    public static final Component FAIL_MISSING_HASTE = Component.translatable("bedrockminer.fail.missing.haste");
    public static final Component FAIL_MISSING_PICKAXE = Component.translatable("bedrockminer.fail.missing.pickaxe");

    public static final Component FAIL_PLACE_PISTON = Component.translatable("bedrockminer.fail.place.piston");
    public static final Component FAIL_PLACE_REDSTONETORCH = Component.translatable("bedrockminer.fail.place.redstonetorch");
    public static final Component FAIL_PLACE_SLIMEBLOCK = Component.translatable("bedrockminer.fail.place.slimeBlock");

    public static final Component COMMAND_TASK_CLEAR = Component.translatable("bedrockminer.command.task.clear");

    public static final Component HANDLE_SEEK = Component.translatable("bedrockminer.handle.seek");

    public static final Component FLOOR_BLACK_LIST_WARN = Component.translatable("bedrockminer.command.floor_black_list.warn");
}

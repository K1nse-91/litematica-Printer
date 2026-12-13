package me.aleksilassila.litematica.printer.guide;

import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;

public class SkipGuide extends Guide {

    public SkipGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected Result onBuildAction(BlockMatchResult state) {
        // 错误方块占位：放行给后续 Guide（DefaultGuide）破坏重放——目标为水/气泡柱的格位
        // 被实体方块占住时必须先挖掉，之后才能走破冰放水流程。WaterGuide 对 WRONG_BLOCK 的
        // "放行"此前会在本指南被 SKIP 截断（表现为"原理图要求水但打印机不挖"）。
        // 其余状态（缺失/正确/状态错）水与气泡柱既无法也不需要普通 Guide 放置，整体跳过
        if (state == BlockMatchResult.WRONG_BLOCK) {
            return Result.PASS;
        }
        return Result.SKIP;
    }
}
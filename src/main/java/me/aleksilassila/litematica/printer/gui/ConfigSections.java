package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.config.IConfigBase;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import static me.aleksilassila.litematica.printer.config.Configs.*;

/** UI metadata only: never registered as configs, and never serialized. Created on demand by the list. */
final class ConfigSections {
    record Section(String key) {
        String title() {return MessageUtils.translatable("litematica_printer.gui.group."+key).getString();}
        String note() {return MessageUtils.translatable("litematica_printer.gui.group."+key+".note").getString();}
    }
    private record Start(String key,IConfigBase config) {}
    private static List<Start> starts(Configs.Page page) {
        return switch(page) {
            case GENERAL -> List.of(new Start("general.operation", Core.WORK_SWITCH), new Start("general.startup", Core.AUTO_ENABLE_PRINTER), new Start("general.scan", Core.CHECK_PLAYER_INTERACTION_RANGE), new Start("general.updates", Core.UPDATE_CHECK));
            case PRINT -> List.of(new Start("print.placement", Print.PRINT_SELECTION_TYPE), new Start("print.pacing", Place.PLACE_INTERVAL), new Start("print.rules", Print.PRINT_SCAN_WHITELIST), new Start("print.corrections", Break.BREAK_WRONG_BLOCK), new Start("print.stock", Print.PRINT_RESERVE_ITEMS));
            case SPECIAL_PRINT -> List.of(new Start("special.fluids", Print.PRINT_WATER), new Start("special.entities", Print.REPAIR_RAIL_SHAPE), new Start("special.interactions", Print.FILL_CAULDRON));
            case EXCAVATE -> List.of(new Start("excavate.pacing", Mine.MINE_SELECTION_TYPE), new Start("excavate.breaking", Break.BREAK_AUTO_TOOL), new Start("excavate.safety", Break.BREAK_AVOID_SUPPORT), new Start("excavate.targets", Break.BREAK_LIMITER), new Start("excavate.trench", Go.AUTO_TRENCH_WALK));
            case FILL_AND_DRAIN -> List.of(new Start("fill", Fill.FILL_SELECTION_TYPE), new Start("drain", Fluid.FLUID_SELECTION_TYPE));
            case BEDROCK -> List.of(new Start("bedrock.targets", Bedrock.BEDROCK_BLOCK_LIST), new Start("bedrock.engine", Bedrock.BEDROCK_ALLOW_SIDE));
            case GO -> List.of(new Start("go.targets", Go.PRINT_SCAN_AUTOWALK), new Start("go.scan", Go.PRINT_SCAN_SECTION_ORDER), new Start("go.routing", Go.GO_TIME_LIMIT), new Start("go.costs", Go.GO_MAX_FALL), new Start("go.ghast", Go.GHAST_PATHFIND));
            case RENDER -> List.of(new Start("render.hud", Core.RENDER_HUD)
                //#if MC >= 260100
                //$$ , new Start("render.verifier", Core.VERIFIER_OPTIMIZED)
                //#endif
                );
            case MATERIALS -> List.of(new Start("materials.refill", Core.QUICK_SHULKER), new Start("materials.remote", Special.TAKE_IT_OUT_REFILL), new Start("materials.sync", Special.SYNC_INVENTORY_CHECK), new Start("materials.eating", Special.EAT), new Start("materials.autoManage", Special.AUTO_MANAGE_INVENTORY), new Start("materials.compat", Special.AUTO_SNEAK_WALK));
            case HOTKEYS -> List.of(new Start("keys.modes", Hotkeys.OPEN_SCREEN), new Start("keys.tools", Hotkeys.PRINT_ICE_FOR_WATER_HOTKEY));
        };
    }
    static Map<IConfigBase,Section> map(Configs.Page page) {
        List<Start> starts=starts(page);Map<IConfigBase,Section> result=new IdentityHashMap<>();
        Section current=null;
        for(IConfigBase config:Configs.getPageOptions(page)) {
            for(Start start:starts) if(start.config()==config) current=new Section(start.key());
            if(current!=null) result.put(config,current);
        }
        return result;
    }
}

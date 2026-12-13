package me.aleksilassila.litematica.printer.config;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fi.dy.masa.malilib.config.*;
import fi.dy.masa.malilib.config.options.*;
import fi.dy.masa.malilib.event.InputEventHandler;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.hotkeys.IHotkey;
import fi.dy.masa.malilib.hotkeys.KeyAction;
import fi.dy.masa.malilib.hotkeys.KeybindSettings;
import fi.dy.masa.malilib.util.restrictions.UsageRestriction;
import fi.dy.masa.malilib.config.ConfigManager;
import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.enums.*;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.ModUtils;
import me.aleksilassila.litematica.printer.gui.ConfigUi;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.Blocks;

import java.io.File;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.EnumMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

//#if MC >= 12111
import fi.dy.masa.malilib.util.data.json.JsonUtils;
//#else
//$$ import fi.dy.masa.malilib.util.JsonUtils;
//#endif
public class Configs extends ConfigBuilders implements IConfigHandler {
    private static final Configs INSTANCE = new Configs();

    private static final String FILE_PATH = "./config/" + Reference.MOD_ID + ".json";
    private static final File CONFIG_DIR = new File("./config");

    private static final KeybindSettings GUI_NO_ORDER = KeybindSettings.create(KeybindSettings.Context.GUI, KeyAction.PRESS, false, false, false, true);

    // 配置页面是否可视(函数式, 动态获取, 全局统一使用)
    private static final BooleanSupplier isLoadCloudStoreLoaded = ModUtils::isCloudStoreLoaded;
    private static final BooleanSupplier isSingle = () -> Core.WORK_MODE.getOptionListValue().equals(WorkingModeType.SINGLE);
    private static final BooleanSupplier isMulti = () -> Core.WORK_MODE.getOptionListValue().equals(WorkingModeType.MULTI);





    public enum Page {
        GENERAL("general"),
        PRINT("print"),
        SPECIAL_PRINT("specialPrint"),
        EXCAVATE("mine"),
        FILL_AND_DRAIN("fill"),
        BEDROCK("bedrock"),
        GO("go"),
        RENDER("render"),
        MATERIALS("materials"),
        HOTKEYS("hotkeys");

        private final I18n i18n;

        Page(String key) {
            this.i18n = I18n.of("category." + key);
        }

        public I18n getI18n() {
            return this.i18n;
        }
    }

    private static final Map<Page, ImmutableList<IConfigBase>> MENU_OPTIONS = createMenuOptions();
    public static final ImmutableList<IConfigBase> OPTIONS;
    public static final ImmutableList<IHotkey> HOTKEYS;

    static {
        ImmutableList.Builder<IConfigBase> options = ImmutableList.builder();
        for (Page page : Page.values()) {
            options.addAll(getPageOptions(page));
        }
        OPTIONS = options.build();
        HOTKEYS = OPTIONS.stream().filter(IHotkey.class::isInstance)
                .map(IHotkey.class::cast).collect(ImmutableList.toImmutableList());
    }

    public static ImmutableList<IConfigBase> getPageOptions(Page page) {
        return MENU_OPTIONS.get(page);
    }

    private static Map<Page, ImmutableList<IConfigBase>> createMenuOptions() {
        Map<Page, ImmutableList<IConfigBase>> pages = new EnumMap<>(Page.class);
        pages.put(Page.GENERAL, ImmutableList.of(
                Core.WORK_SWITCH,
                Core.WORK_MODE,
                Core.WORK_MODE_TYPE,
                Core.PRINT,
                Core.MINE,
                Core.TRENCH,
                Core.FILL,
                Core.FLUID,
                Core.AUTO_ENABLE_PRINTER,
                Core.AUTO_DISABLE_PRINTER,
                Core.LAG_CHECK,
                Core.LAG_CHECK_MAX,
                Core.CHECK_PLAYER_INTERACTION_RANGE,
                Core.WORK_RANGE,
                Core.ITERATOR_SHAPE,
                Core.ITERATION_ORDER,
                Core.X_REVERSE,
                Core.Y_REVERSE,
                Core.Z_REVERSE,
                Core.ITERATION_TIME_LIMIT,
                Core.UPDATE_CHECK,
                Core.UPDATE_REPOSITORY,
                Core.DEBUG_OUTPUT
        ));
        pages.put(Page.PRINT, ImmutableList.of(
                Print.PRINT_SELECTION_TYPE,
                Place.PRINT_USE_PACKET,
                Place.PRINT_SOUND,
                Place.USE_SERVUX_PROTOCOL,
                Place.PLACE_IN_AIR,
                Place.PRINT_FORCED_SNEAK,
                Place.PRINT_FAST_DIRECTIONAL_PLACEMENT,
                Place.PLACE_DEFAULT_DIRECTION,
                Place.PLACE_INTERVAL,
                Place.PLACE_BLOCKS_PER_TICK,
                Place.PLACE_SAME_ITEM_FIRST,
                Place.ITEM_SWITCH_INTERVAL,
                Place.PLACE_COOLDOWN,
                Place.FALLING_CHECK,
                Print.PRINT_SCAN_WHITELIST,
                Print.PRINT_SCAN_WHITELIST_LIST,
                Print.PRINT_SKIP,
                Print.PRINT_SKIP_LIST,
                Print.PRINT_REPLACE,
                Print.REPLACEABLE_LIST,
                Print.SUBSTITUTE_PLACEMENT,
                Print.SUBSTITUTE_LIST,
                Break.BREAK_WRONG_BLOCK,
                Break.BREAK_EXTRA_BLOCK,
                Break.BREAK_WRONG_STATE_BLOCK,
                Print.PRINT_RESERVE_ITEMS,
                Print.PRINT_RESERVE_ITEM_COUNT,
                Print.PRINT_SKIP_SHULKER,
                Print.PRINT_ONLY_EMPTY_SHULKER,
                Print.PRINT_SHULKER_AFTER_ORDINARY
        ));
        pages.put(Page.SPECIAL_PRINT, ImmutableList.of(
                Print.PRINT_WATER,
                Print.PRINT_LAVA,
                Print.PRINT_FLUID_SAFE_ENCLOSURE,
                Print.SKIP_WATERLOGGED_BLOCK,
                Print.PRINT_ICE_FOR_WATER,
                Print.PRINT_WATER_BUCKET,
                Print.REPAIR_RAIL_SHAPE,
                Print.PRINT_MINECART,
                Print.PRINT_RAILLESS_MINECART,
                Print.PRINT_ITEM_FRAME,
                Print.PRINT_ARMOR_STAND,
                Print.FILL_CAULDRON,
                Print.FILL_COMPOSTER,
                Print.FILL_COMPOSTER_WHITELIST,
                Print.STRIP_LOGS,
                Print.NOTE_BLOCK_TUNING,
                Print.SAFELY_OBSERVER,
                Print.BONEMEAL_CROPS,
                Print.BONEMEAL_CROPS_CLICKS
        ));
        pages.put(Page.EXCAVATE, ImmutableList.of(
                Mine.MINE_SELECTION_TYPE,
                Mine.BREAK_INTERVAL,
                Mine.BREAK_BLOCKS_PER_TICK,
                Mine.BREAK_PARALLEL,
                Core.MOVE_ADAPTIVE_ITERATION,
                Core.MOTION_AHEAD,
                Break.BREAK_AUTO_TOOL,
                Break.BREAK_USE_PACKET,
                Break.BREAK_SOUND,
                Break.BREAK_USE_DELAYED_DESTROY,
                Break.BREAK_CHECK_HARDNESS,
                Break.BREAK_PROGRESS_THRESHOLD,
                Break.BREAK_COOLDOWN,
                Break.BREAK_NON_BLOCKING,
                Break.BREAK_INSTANT_MINE,
                Break.BREAK_INSTANT_MINE_LIST,
                Break.BREAK_AVOID_SUPPORT,
                Break.BREAK_AVOID_FLUID,
                Break.BREAK_FLUID_STRATEGY,
                Break.BREAK_FLUID_LIST,
                Break.BREAK_LIMITER,
                Break.BREAK_LIMIT,
                Break.BREAK_WHITELIST,
                Break.BREAK_BLACKLIST,
                Mine.EXCAVATE_LIMITER,
                Mine.EXCAVATE_LIMIT,
                Mine.EXCAVATE_WHITELIST,
                Mine.EXCAVATE_BLACKLIST,
                Go.AUTO_TRENCH_WALK,
                Go.AUTO_TRENCH_STEP_Y,
                Go.AUTO_TRENCH_BRIDGE,
                Go.GO_BRIDGE_COST
        ));
        pages.put(Page.FILL_AND_DRAIN, ImmutableList.of(
                Fill.FILL_SELECTION_TYPE,
                Fill.FILL_BLOCK_MODE,
                Fill.FILL_BLOCK_LIST,
                Fill.FILL_BLOCK_FACING,
                Fluid.FLUID_SELECTION_TYPE,
                Fluid.FLUID_INCLUDE_TOUCHING,
                Fluid.FILL_FLOWING_FLUID,
                Fluid.FLUID_CLEAR_WATERLOGGED,
                Fluid.FLUID_REPLACE_BLOCK_LIST,
                Fluid.FLUID_LIST
        ));
        pages.put(Page.BEDROCK, ImmutableList.of(
                Bedrock.BEDROCK_BLOCK_LIST,
                Bedrock.BEDROCK_INTERVAL,
                Bedrock.BEDROCK_BLOCKS_PER_TICK,
                Bedrock.BEDROCK_LIMIT_MAX,
                Bedrock.BEDROCK_ALLOW_SIDE,
                Bedrock.BEDROCK_MULTIPLAYER_ADAPTIVE,
                Bedrock.BEDROCK_EXTERNAL_MINER
        ));
        pages.put(Page.GO, ImmutableList.of(
                Go.PRINT_SCAN_AUTOWALK,
                Go.PATH_NEAREST_TARGET,
                Go.PATH_TARGET_CANDIDATE_LIMIT,
                Go.GO_SCAN_EXTRA_BLOCKS,
                Go.GO_SCAN_WRONG_BLOCKS,
                Go.WALK_SCAN_WHITELIST,
                Go.WALK_SCAN_WHITELIST_LIST,
                Go.PRINT_SCAN_SECTION_ORDER,
                Go.PRINT_SCAN_X_REVERSE,
                Go.PRINT_SCAN_Y_REVERSE,
                Go.PRINT_SCAN_Z_REVERSE,
                Go.GO_TIME_LIMIT,
                Go.GO_COST_LIMIT_FACTOR,
                Go.GO_HEURISTIC_WEIGHT,
                Go.GO_DEVIATION_STOP,
                Go.GO_DEVIATION_DISTANCE,
                Go.GO_TAKEOVER_VIEW,
                Go.GO_VIEW_OFFSET,
                Go.GO_MAX_FALL,
                Go.GO_WALK_COST,
                Go.GO_WALK_DIAGONAL_COST,
                Go.GO_JUMP_UP_COST,
                Go.GO_WATER_COST,
                Go.GO_LADDER_COST,
                Go.GO_LADDER_EXIT_COST,
                Go.GO_FORCE_SPRINT,
                Go.GO_SPRINT_COST,
                Go.GO_PARKOUR_COST,
                Go.GO_MAX_SPEED,
                Go.GO_WAYPOINT_TIMEOUT,
                Go.GHAST_PATHFIND,
                Go.GO_GHAST_COST_ORTHO,
                Go.GO_GHAST_COST_DIAG2,
                Go.GO_GHAST_COST_DIAG3,
                Go.GO_GHAST_ASCEND_MULT,
                Go.GO_GHAST_DESCEND_MULT,
                Go.GO_GHAST_WALL_PENALTY,
                Go.GO_GHAST_VERT_LATE_WEIGHT,
                Go.GO_GHAST_TURN_PENALTY,
                Go.GO_GHAST_WAYPOINT_TIMEOUT
        ));
        pages.put(Page.RENDER, ImmutableList.<IConfigBase>builder()
                .add(Core.RENDER_HUD)
                .add(Core.RENDER_HUD_STYLE)
                .add(Core.RENDER_HUD_X)
                .add(Core.RENDER_HUD_Y)
                .add(Core.RENDER_HUD_SCALE)
                //#if MC >= 260100
                //$$ .add(Core.VERIFIER_OPTIMIZED)
                //$$ .add(Special.RENDER_ONLY_BLOCKS)
                //$$ .add(Special.RENDER_ONLY_BLOCK_LIST)
                //#endif
                .build());
        pages.put(Page.MATERIALS, ImmutableList.of(
                Core.QUICK_SHULKER,
                Core.QUICK_SHULKER_MAX_STACKS,
                Core.QUICK_SHULKER_COOLDOWN,
                Core.HAND_RESTOCK_SHULKER_COMPAT,
                Special.TAKE_IT_OUT_REFILL,
                Special.PRINT_CLOUD_STORE_REFILL,
                Special.PRINT_CLOUD_STORE_MANUAL_REFILL,
                Special.PRINT_CLOUD_STORE_MIDDLE_CLICK_FORCE,
                Special.PRINT_CLOUD_STORE_REFILL_COOLDOWN,
                Special.PRINT_CLOUD_STORE_REFILL_AMOUNT,
                Special.REFILL_SCROLL_REVERSE,
                Special.SYNC_INVENTORY_CHECK,
                Special.SYNC_INVENTORY_CRAFTER,
                Special.SYNC_PACKET_LIMIT,
                Special.SYNC_INVENTORY_COLOR,
                Special.SYNC_HIGHLIGHT_RENDER_DISTANCE,
                Special.SYNC_INVENTORY_THROUGH_BLOCKS,
                Special.EAT,
                Special.EAT_HUNGER_THRESHOLD,
                Special.EAT_BLACKLIST,
                Special.EAT_HURT_CANCEL_COOLDOWN,
                Special.EAT_OPERATION_COOLDOWN,
                Special.AUTO_MANAGE_INVENTORY,
                Special.AUTO_MANAGE_MODE,
                Special.AUTO_MANAGE_LIST_TYPE,
                Special.AUTO_MANAGE_WHITELIST,
                Special.AUTO_MANAGE_BLACKLIST,
                Special.AUTO_MANAGE_INTERVAL,
                Special.AUTO_MANAGE_DROP_BATCH_SIZE,
                Special.AUTO_MANAGE_DROP_HOTBAR,
                Special.AUTO_SNEAK_WALK,
                Special.UNLOCK_BEACON_EFFECTS,
                Special.TWEAKEROO_ANGEL_BLOCK_MAY_BUILD
        ));
        pages.put(Page.HOTKEYS, ImmutableList.of(
                Hotkeys.OPEN_SCREEN,
                Hotkeys.WORK_SWITCH_HOTKEY,
                Hotkeys.CLOSE_ALL_MODE,
                Hotkeys.SWITCH_PRINTER_MODE,
                Hotkeys.PRINT_HOTKEY,
                Hotkeys.MINE_HOTKEY,
                Hotkeys.FILL_HOTKEY,
                Hotkeys.FLUID_HOTKEY,
                Hotkeys.BEDROCK,
                Hotkeys.PRINT_ICE_FOR_WATER_HOTKEY,
                Hotkeys.SCAN_AUTOWALK_HOTKEY,
                Hotkeys.AUTO_MANAGE_INVENTORY_HOTKEY,
                Hotkeys.AUTO_SNEAK_WALK_HOTKEY,
                Hotkeys.HUD_DRAG,
                Hotkeys.SYNC_INVENTORY,
                Hotkeys.REFILL_AMOUNT_ADJUST
        ));
        return pages;
    }

    public static class Core {
        // 打印状态
        public static final ConfigBoolean WORK_SWITCH = bool("workingSwitch")
                .defaultValue(false)
                .build();

        // 核心 - 模式切换
        public static final ConfigOptionList WORK_MODE = optionList("modeSwitch")
                .defaultValue(WorkingModeType.SINGLE)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 多模 - 打印
        public static final ConfigBoolean PRINT = bool("print")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 多模 - 挖掘
        public static final ConfigBoolean MINE = bool("mine")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 多模 - 挖沟
        public static final ConfigBoolean TRENCH = bool("trench")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 多模 - 填充
        public static final ConfigBoolean FILL = bool("fill")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 多模 - 排流体
        public static final ConfigBoolean FLUID = bool("fluid")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 核心 - 单模模式
        public static final ConfigOptionList WORK_MODE_TYPE = optionList("printerMode")
                .defaultValue(PrintModeType.PRINTER)
                .setVisible(isSingle) // 仅单模式时显示
                .build();

        // 核心 - 工作半径
        public static final ConfigInteger WORK_RANGE = integer("workRange")
                .defaultValue(6)
                .range(1, 256)
                .build();

        // 核心 - 迭代占用时长（毫秒）
        public static final ConfigInteger ITERATION_TIME_LIMIT = integer("iterationTimeLimit")
                .defaultValue(8)
                .range(0, 32)
                .build();

        // 验证器优化：开启后投影验证器改用优化版实现（按子区块分桶存储 + 后台线程扫描 +
        // 全路径时长预算），重进服务器后生效
        public static final ConfigBoolean VERIFIER_OPTIMIZED = bool("verifierOptimized")
                .defaultValue(false)
                .build();

        // 核心 - 检查玩家方块交互范围
        public static final ConfigBoolean CHECK_PLAYER_INTERACTION_RANGE = bool("checkPlayerInteractionRange")
                .defaultValue(true)
                .build();

        // 核心 - 延迟检测
        public static final ConfigBoolean LAG_CHECK = bool("printerLagCheck")
                .defaultValue(true)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigInteger LAG_CHECK_MAX = integer("printerLagCheckMax")
                .defaultValue(20)
                .range(20, 1200)
                .build();

        // 核心 - 迭代区域形状
        public static final ConfigOptionList ITERATOR_SHAPE = optionList("printerIteratorShape")
                .defaultValue(RadiusShapeType.SPHERE)
                .build();

        // 核心 - 遍历顺序
        public static final ConfigOptionList ITERATION_ORDER = optionList("printerIteratorMode")
                .defaultValue(IterationOrderType.XZY)
                .build();

        // 核心 - 迭代X轴反向
        public static final ConfigBoolean X_REVERSE = bool("printerXAxisReverse")
                .defaultValue(false)
                .build();

        // 核心 - 迭代Y轴反向
        public static final ConfigBoolean Y_REVERSE = bool("printerYAxisReverse")
                .defaultValue(false)
                .build();

        // 核心 - 迭代Z轴反向
        public static final ConfigBoolean Z_REVERSE = bool("printerZAxisReverse")
                .defaultValue(false)
                .build();

        // 核心 - 运动感知扫描：高速移动时优先扫描移动方向，避免新进入的层漏扫
        public static final ConfigBoolean MOVE_ADAPTIVE_ITERATION = bool("moveAdaptiveIteration")
                .defaultValue(true)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 核心 - 运动方向预扫余量（格）
        public static final ConfigInteger MOTION_AHEAD = integer("motionAheadBlocks")
                .defaultValue(3)
                .range(0, 16)
                .build();

        // 核心 - 显示打印机HUD
        public static final ConfigBoolean RENDER_HUD = bool("renderHud")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 核心 - 自动禁用打印机
        public static final ConfigBoolean AUTO_DISABLE_PRINTER = bool("printerAutoDisable")
                .defaultValue(true)
                .build();

        // 核心 - 进入服务器自启动打印机
        public static final ConfigBoolean AUTO_ENABLE_PRINTER = bool("printerAutoEnable")
                .defaultValue(false)
                .build();

        // 核心 - 调试输出
        public static final ConfigBoolean DEBUG_OUTPUT = bool("debugOutput")
                .defaultValue(false)
                .build();

        // 核心 - 快捷潜影盒-自动补货
        public static final ConfigBoolean HAND_RESTOCK_SHULKER_COMPAT = bool("handRestockShulkerCompat")
                .defaultValue(false)
                .build();

        // 核心 - 快捷潜影盒开关
        public static final ConfigBoolean QUICK_SHULKER = bool("quickShulker")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 核心 - 快捷潜影盒最大取货数量（物品堆数）
        public static final ConfigInteger QUICK_SHULKER_MAX_STACKS = integer("quickShulkerMaxStacks")
                .defaultValue(1)
                .range(1, 27)
                .build();

        // 核心 - 快捷潜影盒冷却时间
        public static final ConfigInteger QUICK_SHULKER_COOLDOWN = integer("quickShulkerCooldown")
                .defaultValue(10)
                .range(0, 20)
                .build();

        // Read at draw time by both live HUD and F9; loading this option has no UI side effects.
        public static final ConfigOptionList RENDER_HUD_STYLE = optionList("renderHudStyle")
                .defaultValue(HudStyleType.FROST_MIST)
                .build();

        public static final ConfigInteger RENDER_HUD_X = integer("renderHudX")
                .defaultValue(10).range(0, 4096)
                .build();

        public static final ConfigInteger RENDER_HUD_Y = integer("renderHudY")
                .defaultValue(10).range(0, 4096)
                .build();

        public static final ConfigInteger RENDER_HUD_SCALE = integer("renderHudScale")
                .defaultValue(100).range(50, 200)
                .build();

        public static final ConfigBoolean UPDATE_CHECK = bool("updateCheck")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigString UPDATE_REPOSITORY = string("updateRepository")
                .defaultValue("")
                .build();

    }

    public static class Print {
        // 选区类型
        public static final ConfigOptionList PRINT_SELECTION_TYPE = optionList("printSelectionType")
                .defaultValue(SelectionType.LITEMATICA_RENDER_LAYER)
                .build();

        // 只打印空潜影盒
        public static final ConfigBoolean PRINT_ONLY_EMPTY_SHULKER = bool("printOnlyEmptyShulker")
                .defaultValue(false)
                .build();

        // 跳过潜影盒打印：直接跳过所有潜影盒的放置
        public static final ConfigBoolean PRINT_SKIP_SHULKER = bool("printSkipShulker")
                .defaultValue(false)
                .build();

        // 潜影盒后置：交换范围∩渲染层内普通方块（不含水/含水）未放完时跳过潜影盒的放置
        public static final ConfigBoolean PRINT_SHULKER_AFTER_ORDINARY = bool("printShulkerAfterOrdinary")
                .defaultValue(true)
                .build();

        // 自动放置矿车
        public static final ConfigBoolean PRINT_MINECART = bool("printMinecart")
                .defaultValue(false)
                .build();

        // 无轨矿车垫轨放置
        public static final ConfigBoolean PRINT_RAILLESS_MINECART = bool("printRaillessMinecart")
                .defaultValue(false)
                .build();

        // 自动放置展示框
        public static final ConfigBoolean PRINT_ITEM_FRAME = bool("printItemFrame")
                .defaultValue(false)
                .build();

        // 自动放置盔甲架
        public static final ConfigBoolean PRINT_ARMOR_STAND = bool("printArmorStand")
                .defaultValue(false)
                .build();

        // 铁轨形态修复
        public static final ConfigBoolean REPAIR_RAIL_SHAPE = bool("printRepairRailShape")
                .defaultValue(false)
                .build();

        // 跳过放置
        public static final ConfigBoolean PRINT_SKIP = bool("printSkip")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 跳过放置名单
        public static final ConfigStringList PRINT_SKIP_LIST = stringList("printSkipList")
                .build();

        // 扫描白名单：开启且列表非空时，打印只扫描/放置列表内方块（只管打印；
        // 扫描自动寻路的目标过滤用「寻路」目录的寻路扫描白名单）
        public static final ConfigBoolean PRINT_SCAN_WHITELIST = bool("printScanWhitelist")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 扫描白名单列表（匹配格式同跳过放置名单）
        public static final ConfigStringList PRINT_SCAN_WHITELIST_LIST = stringList("printScanWhitelistList")
                .build();

        // 保留打印耗材
        public static final ConfigBoolean PRINT_RESERVE_ITEMS = bool("printReserveItems")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 打印耗材保留数量
        public static final ConfigInteger PRINT_RESERVE_ITEM_COUNT = integer("printReserveItemCount")
                .defaultValue(1)
                .range(1, 64)
                .build();

        // 覆盖打印
        public static final ConfigBoolean PRINT_REPLACE = bool("printReplace")
                .defaultValue(true)
                .build();

        // 覆盖方块列表
        public static final ConfigStringList REPLACEABLE_LIST = stringList("printReplaceableList")
                .defaultValue(Blocks.SNOW, Blocks.LAVA, Blocks.WATER, Blocks.BUBBLE_COLUMN, Blocks.SHORT_GRASS)
                .build();

        // 代替放置：目标方块缺失时允许用"代替列表"中登记的方块顶替放置（优先使用目标本体）
        public static final ConfigBoolean SUBSTITUTE_PLACEMENT = bool("printSubstitutePlacement")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 代替列表：每行一条"代替1,代替2,...:目标"，行内可用 ; 分隔多条规则；
        // 名称严格匹配注册路径/完整ID/精确译名（不做模糊/拼音搜索），
        // "," ";" 与全角 "，" "；" "：" 均可作为分隔符
        public static final ConfigStringList SUBSTITUTE_LIST = stringList("printSubstituteList")
                .defaultValue(
                        "tube_coral:dead_tube_coral",
                        "tube_coral_block:dead_tube_coral_block",
                        "tube_coral_fan:dead_tube_coral_fan",
                        "tube_coral_wall_fan:dead_tube_coral_wall_fan",
                        "brain_coral:dead_brain_coral",
                        "brain_coral_block:dead_brain_coral_block",
                        "brain_coral_fan:dead_brain_coral_fan",
                        "brain_coral_wall_fan:dead_brain_coral_wall_fan",
                        "bubble_coral:dead_bubble_coral",
                        "bubble_coral_block:dead_bubble_coral_block",
                        "bubble_coral_fan:dead_bubble_coral_fan",
                        "bubble_coral_wall_fan:dead_bubble_coral_wall_fan",
                        "fire_coral:dead_fire_coral",
                        "fire_coral_block:dead_fire_coral_block",
                        "fire_coral_fan:dead_fire_coral_fan",
                        "fire_coral_wall_fan:dead_fire_coral_wall_fan",
                        "horn_coral:dead_horn_coral",
                        "horn_coral_block:dead_horn_coral_block",
                        "horn_coral_fan:dead_horn_coral_fan",
                        "horn_coral_wall_fan:dead_horn_coral_wall_fan"
                )
                .build();

        // 破冰放水
        public static final ConfigBoolean PRINT_ICE_FOR_WATER = bool("printIceForWater")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 水桶放水：破冰放水化不出水时（下方悬空、下界等），改用水桶直接往空格倒一格水。
        // 默认关闭，前置为「破冰放水」开启
        public static final ConfigBoolean PRINT_WATER_BUCKET = bool("printWaterBucket")
                .defaultValue(false)
                .build();

        // 跳过含水方块
        public static final ConfigBoolean SKIP_WATERLOGGED_BLOCK = bool("printSkipWaterlogged")
                .defaultValue(false)
                .build();

        // 自动放置水（水桶直接倒水源 & 干含水方块注水）
        public static final ConfigBoolean PRINT_WATER = bool("printWater")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 自动放置岩浆（岩浆桶直接倒岩浆源）
        public static final ConfigBoolean PRINT_LAVA = bool("printLava")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 流体安全封口检查
        public static final ConfigBoolean PRINT_FLUID_SAFE_ENCLOSURE = bool("printFluidSafeEnclosure")
                .defaultValue(true)
                .build();

        // 装填炼药锅：开启后用空桶/水桶/熔岩桶/细雪桶右键处理炼药锅（填充与舀出）；
        // 炼药锅（含装水/熔岩/细雪）任何时候都不会被打印机当作错误方块破坏
        public static final ConfigBoolean FILL_CAULDRON = bool("printFillCauldron")
                .defaultValue(false)
                .build();

        // 自动去皮
        public static final ConfigBoolean STRIP_LOGS = bool("printAutoStripLogs")
                .defaultValue(false)
                .build();

        // 音符盒自动调音
        public static final ConfigBoolean NOTE_BLOCK_TUNING = bool("printAutoTuning")
                .defaultValue(true)
                .build();

        // 侦测器安全放置
        public static final ConfigBoolean SAFELY_OBSERVER = bool("printSafelyObserver")
                .defaultValue(true)
                .build();

        // 堆肥桶自动填充
        public static final ConfigBoolean FILL_COMPOSTER = bool("printAutoFillComposter")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 堆肥桶白名单
        public static final ConfigStringList FILL_COMPOSTER_WHITELIST = stringList("printAutoFillComposterWhitelist")
                .build();

        // 农作物催熟
        public static final ConfigBoolean BONEMEAL_CROPS = bool("printBonemealCrops")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 农作物催熟连点次数
        public static final ConfigInteger BONEMEAL_CROPS_CLICKS = integer("printBonemealCropsClicks")
                .defaultValue(10)
                .range(1, 32)
                .build();

    }

    /**
     * 放置目录：放置行为的发包方式与节奏（协议、空中放置、潜行、方向、
     * 工作间隔/每刻数量/冷却/物品切换、下落方块检查、音效）。
     * 上游原本为独立「放置」目录，二改合并进「打印」后拆回。
     */
    public static class Place {
        // 使用数据包放置
        public static final ConfigBoolean PRINT_USE_PACKET = bool("placeUsePacket")
                .defaultValue(false)
                .build();

        // 放置音效
        public static final ConfigBoolean PRINT_SOUND = bool("printSound")
                .defaultValue(true)
                .build();

        // 使用servux协议
        public static final ConfigBoolean USE_SERVUX_PROTOCOL = bool("useServuxProtocol")
                .defaultValue(false)
                .build();

        // 凭空放置
        public static final ConfigBoolean PLACE_IN_AIR = bool("placeInAir")
                .defaultValue(true)
                .build();

        // 快速方向性方块放置（纯客户端原版交互优化）
        public static final ConfigBoolean PRINT_FAST_DIRECTIONAL_PLACEMENT = bool("printFastDirectionalPlacement")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 强制放置方向（所有放置动作一律使用该方向，无视实际支撑面要求）
        public static final ConfigOptionList PLACE_DEFAULT_DIRECTION = optionList("placeDefaultDirection")
                .defaultValue(DefaultPlaceDirectionType.NONE)
                .build();

        // 始终潜行
        public static final ConfigBoolean PRINT_FORCED_SNEAK = bool("printForcedSneak")
                .defaultValue(false)
                .build();

        // 核心 - 工作间隔
        public static final ConfigInteger PLACE_INTERVAL = integer("placeInterval")
                .defaultValue(1)
                .range(0, 20)
                .build();

        // 每刻放置方块数
        public static final ConfigInteger PLACE_BLOCKS_PER_TICK = integer("placeBlocksPerTick")
                .defaultValue(1)
                .range(0, 256)
                .build();

        public static final ConfigBoolean PLACE_SAME_ITEM_FIRST = bool("placeSameItemFirst")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigInteger ITEM_SWITCH_INTERVAL = integer("itemSwitchInterval")
                .defaultValue(0)
                .range(0, 200)
                .build();

        // 放置冷却
        public static final ConfigInteger PLACE_COOLDOWN = integer("placeCooldown")
                .defaultValue(3)
                .range(1, 64)
                .build();

        // 下落方块检查
        public static final ConfigBoolean FALLING_CHECK = bool("printFallingBlockCheck")
            .defaultValue(true)
            .build();

    }

    public static class Special {
        public static final ConfigBoolean AUTO_SNEAK_WALK = bool("autoSneakWalk")
                .defaultValue(false)
                .addValueChangeListener(config -> me.aleksilassila.litematica.printer.utils.AutoSneakWalkController.onToggleChanged())
                .build();

        // 信标效果限制绕过
        public static final ConfigBoolean UNLOCK_BEACON_EFFECTS = bool("unlockBeaconEffects")
                .defaultValue(false)
                .build();

        // Tweakeroo - 放宽凭空放置限制
        public static final ConfigBoolean TWEAKEROO_ANGEL_BLOCK_MAY_BUILD = bool("tweakerooAngelBlockMayBuild")
                .defaultValue(false)
                .setVisible(ModUtils::isTweakerooLoaded)
                .build();

        // 仅渲染方块：开启后投影模组的原理图只渲染"仅渲染方块列表"内的方块，
        // 不在列表内的方块连同其缺失/多余高亮线框完全不显示
        // 仅 26.x 注册进设置界面；1.21.11 已由 litematica-DSH 原生提供，该版本既不显示也不生效
        public static final ConfigBoolean RENDER_ONLY_BLOCKS = bool("renderOnlyBlocks")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 仅渲染方块列表：严格匹配注册路径 / 完整ID / 精确译名；开关开启且列表为空时不渲染任何方块
        public static final ConfigStringList RENDER_ONLY_BLOCK_LIST = stringList("renderOnlyBlockList")
                .build();

        // 云仓库-打印机补货：打印时缺货自动向云仓库下单
        public static final ConfigBoolean PRINT_CLOUD_STORE_REFILL = bool("printCloudStoreRefill")
                .defaultValue(false)
                .setVisible(isLoadCloudStoreLoaded) // 仅云仓库 Mod 加载时显示
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 云仓库-手动补货：鼠标中键点击方块时，背包无该物品则向云仓库下单
        public static final ConfigBoolean PRINT_CLOUD_STORE_MANUAL_REFILL = bool("printCloudStoreManualRefill")
                .defaultValue(false)
                .setVisible(isLoadCloudStoreLoaded) // 仅云仓库 Mod 加载时显示
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 云仓库补货冷却时间（秒）
        public static final ConfigInteger PRINT_CLOUD_STORE_REFILL_COOLDOWN = integer("printCloudStoreRefillCooldown")
                .defaultValue(300)
                .range(10, 3600)
                .setVisible(isLoadCloudStoreLoaded)
                .build();

        // 云仓库单次取货数量
        public static final ConfigInteger PRINT_CLOUD_STORE_REFILL_AMOUNT = integer("printCloudStoreRefillAmount")
                .defaultValue(64)
                .range(1, 64)
                .setVisible(isLoadCloudStoreLoaded)
                .build();

        // 云仓库取货数量滚动方向反转
        public static final ConfigBoolean REFILL_SCROLL_REVERSE = bool("refillScrollReverse")
                .defaultValue(false)
                .setVisible(isLoadCloudStoreLoaded) // 仅云仓库 Mod 加载时显示
                .build();

        // 云仓库鼠标中键强制取货：开启后，鼠标中键取货不再检查背包是否有物品，强制向云仓库发送请求
        public static final ConfigBoolean PRINT_CLOUD_STORE_MIDDLE_CLICK_FORCE = bool("printCloudStoreMiddleClickForce")
                .defaultValue(false)
                .setVisible(isLoadCloudStoreLoaded) // 仅云仓库 Mod 加载时显示
                .build();

        // 暴饮！暴食！触发模式：关闭 / 仅打印机工作时（总开关开启）/ 任何时候
        // 取食链：副手 → 快捷栏 → 背包 →（开启快捷潜影盒时）快捷潜影盒
        public static final ConfigOptionList EAT = optionList("eat")
                .defaultValue(EatMode.OFF)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 饥饿度阈值：饥饿值 ≤ 该值时开吃
        public static final ConfigInteger EAT_HUNGER_THRESHOLD = integer("eatHungerThreshold")
                .defaultValue(14)
                .range(1, 19)
                .build();

        // 进食黑名单：严格匹配注册路径 / 完整ID / 精确译名，列表内的食物永远不会被自动吃掉
        public static final ConfigStringList EAT_BLACKLIST = stringList("eatBlacklist")
                .defaultValue(
                        "minecraft:rotten_flesh",
                        "minecraft:golden_apple",
                        "minecraft:enchanted_golden_apple",
                        "minecraft:beef",
                        "minecraft:porkchop",
                        "minecraft:chicken",
                        "minecraft:mutton",
                        "minecraft:rabbit",
                        "minecraft:cod",
                        "minecraft:salmon",
                        "minecraft:tropical_fish",
                        "minecraft:potato",
                        "minecraft:pufferfish",
                        "minecraft:suspicious_stew",
                        "minecraft:chorus_fruit",
                        "minecraft:poisonous_potato",
                        "minecraft:spider_eye"
                )
                .build();

        // 受伤打断-进食冷却（秒）：进食中受伤立即停止并在该秒数内不再触发；0 = 受伤不打断
        public static final ConfigInteger EAT_HURT_CANCEL_COOLDOWN = integer("eatHurtCancelCooldown")
                .defaultValue(7)
                .range(0, 60)
                .build();

        // 玩家操作 - 进食冷却（单位：gt）：进食前回看该时长的操作窗口——玩家使用物品
        // 或切换物品栏都记为操作，窗口内没有任何操作才允许自动进食；0 = 不检查
        public static final ConfigInteger EAT_OPERATION_COOLDOWN = integer("eatOperationCooldown")
                .defaultValue(0)
                .range(0, 600)
                .build();

        // ===== 容器同步 =====

        // 容器同步 - 开关：开启后同步前先校验玩家背包材料是否齐全，不足则暂不同步
        public static final ConfigBoolean SYNC_INVENTORY_CHECK = bool("syncInventoryCheck")
                .defaultValue(false)
                .build();

        // 容器同步 - 同步合成器：同步时一并同步合成器的槽位禁用状态（先禁用位后物品）；
        // 关闭后只同步物品，不读写禁用位
        public static final ConfigBoolean SYNC_INVENTORY_CRAFTER = bool("syncInventoryCrafter")
                .defaultValue(true)
                .build();

        // 容器同步 - 发包限制：每游戏刻最多发出的点击包数，超出的部分挂起到下一游戏刻继续；
        // 原版一次点击就发一个包且不做节流，整箱同步会在一刻内集中发出上百个包（并可能触发服务端全量重发）
        public static final ConfigInteger SYNC_PACKET_LIMIT = integer("syncPacketLimit")
                .defaultValue(16)
                .range(1, 1024)
                .build();

        // 容器同步 - 高亮颜色
        public static final ConfigColor SYNC_INVENTORY_COLOR = color("syncInventoryColor")
                .defaultValue("#4CFF4CE6")
                .build();

        // 容器同步 - 高亮渲染距离（0 为不限制）
        public static final ConfigInteger SYNC_HIGHLIGHT_RENDER_DISTANCE = integer("syncHighlightRenderDistance")
                .defaultValue(64)
                .range(0, 256)
                .build();

        // 容器同步 - 穿过方块渲染：高亮不做深度测试，被墙挡住的容器也能看到
        public static final ConfigBoolean SYNC_INVENTORY_THROUGH_BLOCKS = bool("syncInventoryThroughBlocks")
                .defaultValue(false)
                .build();

        public static final ConfigBoolean TAKE_IT_OUT_REFILL = bool("takeItOutRefill")
                .defaultValue(false)
                .setVisible(me.aleksilassila.litematica.printer.utils.TakeItOutCompat::isLoaded)
                .build();

        // ===== 背包自动处理（自动丢弃 / 自动装盒）=====

        public static final ConfigBoolean AUTO_MANAGE_INVENTORY = bool("autoManageInventory")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigOptionList AUTO_MANAGE_MODE = optionList("autoManageMode")
                .defaultValue(AutoManageModeType.DROP)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigOptionList AUTO_MANAGE_LIST_TYPE = optionList("autoManageListType")
                .defaultValue(UsageRestriction.ListType.WHITELIST)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigStringList AUTO_MANAGE_WHITELIST = stringList("autoManageWhitelist")
                .build();

        public static final ConfigStringList AUTO_MANAGE_BLACKLIST = stringList("autoManageBlacklist")
                .build();

        public static final ConfigInteger AUTO_MANAGE_INTERVAL = integer("autoManageInterval")
                .defaultValue(2)
                .range(0, 40)
                .build();

        public static final ConfigInteger AUTO_MANAGE_DROP_BATCH_SIZE = integer("autoManageDropBatchSize")
                .defaultValue(8)
                .range(1, 36)
                .build();

        public static final ConfigBoolean AUTO_MANAGE_DROP_HOTBAR = bool("autoManageDropHotbar")
                .defaultValue(false)
                .build();



    }

    /** 「寻路」目录：/go 自动寻路与扫描自动寻路的全部配置 + 寻路扫描白名单 */
    public static class Go {
        // 扫描自动寻路：打印工作时自动寻找待放方块并用寻路载玩家过去
        //（寻路扫描白名单未开启时全量扫描，开启且列表非空时只找列表内/验证器高亮的方块）
        public static final ConfigBoolean PRINT_SCAN_AUTOWALK = bool("printScanAutoWalk")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 自动挖沟寻路：基于两点选区自动来回寻路挖掘并逐层 Y-6
        public static final ConfigBoolean AUTO_TRENCH_WALK = bool("goAutoTrenchWalk")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 自动挖沟每轮下降 Y 格数
        public static final ConfigInteger AUTO_TRENCH_STEP_Y = integer("goAutoTrenchStepY")
                .defaultValue(6)
                .range(1, 16)
                .build();

        // 自动挖沟搭桥垫脚
        public static final ConfigBoolean AUTO_TRENCH_BRIDGE = bool("goAutoTrenchBridge")
                .defaultValue(true)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 搭桥寻路代价权重
        public static final ConfigDouble GO_BRIDGE_COST = doubleValue("goBridgeCost")
                .defaultValue(24.0D)
                .range(1.0D, 100.0D)
                .build();

        // 乐魂寻路：开启后不再走路移动，改为骑乘快乐恶魂做三维飞行移动
        //（需骑乘"可操控"的乐魂：本人为第一乘客、已装备挽具、非静默态；
        //  飞行空间须完全落在原理图预测的空气格内，详见设计方案）
        // 前置总开关：「扫描自动寻路」关闭时本功能整体停用（悬停目标、三维寻路、飞行驱动、
        //  待命期脱困全部关闭），只有手动 /go 行程例外
        public static final ConfigBoolean GHAST_PATHFIND = bool("ghastPathfind")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 最短路径优先：派发时对全部候选做一次多目标寻路，选路径成本最短的目标
        //（关闭 = 维持直线距离最近 + 单目标寻路的旧行为）
        public static final ConfigBoolean PATH_NEAREST_TARGET = bool("pathNearestTarget")
                .defaultValue(true)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 寻路多余方块：扫描自动寻路把"多余方块"（原理图此处为空气、现实却有方块）
        // 作为优先目标——存在多余方块候选时优先前往并等打印机破坏，多个之间按路径最短竞争。
        // 前置：开启「破坏多余方块」（否则打印机不会破坏，寻路过去只会干等）。
        // 注意「扫描白名单」（打印机目录）开启时空气格不在白名单内，多余方块不会被打印机破坏
        public static final ConfigBoolean GO_SCAN_EXTRA_BLOCKS = bool("goScanExtraBlocks")
                .defaultValue(false)
                .build();

        // 寻路错误方块：扫描自动寻路把"错误方块"（原理图此处有方块、现实却是另一种方块，
        // 需先破坏再重放）也作为目标。与寻路多余方块不同，它不参与优先派发，
        // 与待放方块在同一候选池里按路径最短竞争。
        // 前置：开启「破坏错误方块」（否则打印机不会破坏重放，寻路过去只会干等）。
        // 不受「寻路目标白名单」约束（白名单只筛待放方块）；
        // 放错状态（同类方块、仅状态不符）不进入目标，交给打印机路过时自行纠正
        public static final ConfigBoolean GO_SCAN_WRONG_BLOCKS = bool("goScanWrongBlocks")
                .defaultValue(false)
                .build();

        // 多目标候选上限：进入目标集合的候选数上限，超限按直线距离预截（直线距离只作预筛）
        public static final ConfigInteger PATH_TARGET_CANDIDATE_LIMIT = integer("pathTargetCandidateLimit")
                .defaultValue(256)
                .range(16, 1024)
                .build();

        // 寻路目标白名单：开启且列表非空时，扫描自动寻路的<b>待放方块</b>目标只取列表内/
        // 验证器高亮的方块（与打印的"扫描白名单"完全独立，互不影响）。
        // 只筛目标、不影响扫描本身：扫描始终枚举全部方块；「寻路错误方块」「寻路多余方块」
        // 各自有开关，不受本白名单约束
        public static final ConfigBoolean WALK_SCAN_WHITELIST = bool("walkScanWhitelist")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 寻路目标白名单列表（匹配格式同跳过放置名单；判定为"列表命中 ∪ 验证器高亮的缺失方块"）
        public static final ConfigStringList WALK_SCAN_WHITELIST_LIST = stringList("walkScanWhitelistList")
                .build();

        // 子区块扫描顺序（BFS 相邻扩展的轴优先级，每轴先 + 后 -）
        public static final ConfigOptionList PRINT_SCAN_SECTION_ORDER = optionList("printScanSectionOrder")
                .defaultValue(SectionScanOrderType.XZY)
                .build();

        // 子区块扫描 X 轴反向：该轴扩展顺序改为先 - 后 +
        public static final ConfigBoolean PRINT_SCAN_X_REVERSE = bool("printScanXReverse")
                .defaultValue(false)
                .build();

        // 子区块扫描 Y 轴反向：该轴扩展顺序改为先 - 后 +
        public static final ConfigBoolean PRINT_SCAN_Y_REVERSE = bool("printScanYReverse")
                .defaultValue(false)
                .build();

        // 子区块扫描 Z 轴反向：该轴扩展顺序改为先 - 后 +
        public static final ConfigBoolean PRINT_SCAN_Z_REVERSE = bool("printScanZReverse")
                .defaultValue(false)
                .build();

        // 自动寻路：单次寻路计算时长预算（毫秒），后台线程执行
        public static final ConfigInteger GO_TIME_LIMIT = integer("goTimeLimit")
                .defaultValue(500)
                .range(100, 2000)
                .build();

        // 自动寻路：允许走下的最大下落高度（格）
        public static final ConfigInteger GO_MAX_FALL = integer("goMaxFall")
                .defaultValue(3)
                .range(1, 10)
                .build();

        // 自动寻路：寻路成本上限倍数（0 = 不设上限）。以「起点到最近目标的距离下界」为基准，
        // 当搜索中最小 f（已走代价 + 剩余距离下界）超过「下界 × 倍数」时立即判定不可达并返回，
        // 不再把时长预算烧在"目标根本到不了"的探索上（乐魂飞行与走路共用）。
        public static final ConfigInteger GO_COST_LIMIT_FACTOR = integer("goCostLimitFactor")
                .defaultValue(8)
                .range(0, 32)
                .build();

        // 自动寻路：启发值权重（1.0 = 标准 A*，保证配置成本模型下的最短路径；>1 = 加权 A*，
        // 按 f = g + w×h 排序，更贪心——同样预算内更快锁定可用目标，预算被掐断时结果最多约 w 倍）。
        // 只改"先搜哪条路"的排序：可达性/成本上限/多目标收工比较仍按未加权的距离下界判定，
        // 剪枝也只剪"确实不可能更便宜"的节点，不会把走得通的目标误判为无解。
        public static final ConfigDouble GO_HEURISTIC_WEIGHT = doubleValue("goHeuristicWeight")
                .defaultValue(1.0D)
                .range(1.0D, 10.0D)
                .build();

        // ===== 乐魂寻路（飞行）代价 =====
        // 逐条对应「移动方式 → 路程代价」，单位＝几何格；寻路开始时快照一次。
        // 与下方的「行走寻路代价」完全独立，互不影响。

        // 乐魂寻路 - 正交代价：上下／前后／左右移动 1 格（默认 1，即一格）
        public static final ConfigDouble GO_GHAST_COST_ORTHO = doubleValue("goGhastCostOrtho")
                .defaultValue(1.0D)
                .range(0.1D, 10.0D)
                .build();

        // 乐魂寻路 - 面对角代价：同时在两个轴上各移动 1 格（默认 √2＝1.41421356）
        public static final ConfigDouble GO_GHAST_COST_DIAG2 = doubleValue("goGhastCostDiag2")
                .defaultValue(1.41421356D)
                .range(0.1D, 10.0D)
                .build();

        // 乐魂寻路 - 体对角代价：三个轴同时各移动 1 格（默认 √3＝1.7320508）
        public static final ConfigDouble GO_GHAST_COST_DIAG3 = doubleValue("goGhastCostDiag3")
                .defaultValue(1.7320508D)
                .range(0.1D, 10.0D)
                .build();

        // 乐魂寻路 - 上升倍率：凡含上升的步，在上述三档代价上乘该倍率（整数，默认 2：空格上升
        // 推力只有水平的一半；调高更愿意平飞，1 ＝ 上升与平飞同价）。
        // 下限取 1 是为了让启发值（几何路程下界，不含倍率）始终可采纳，A* 的最优性才成立。
        public static final ConfigInteger GO_GHAST_ASCEND_MULT = integer("goGhastAscendMult")
                .defaultValue(2)
                .range(1, 32)
                .build();

        // 乐魂寻路 - 下降倍率：凡含下降的步，在上述三档代价上乘该倍率（整数，默认 2，与上升同价）。
        // 下降要先飞到位再低头（见 GhastFlyer.drive），并不比上升划算，故默认不便宜；
        // 调高更愿意绕开下降段，1 ＝ 下降与平飞同价
        public static final ConfigInteger GO_GHAST_DESCEND_MULT = integer("goGhastDescendMult")
                .defaultValue(2)
                .range(1, 32)
                .build();

        // 乐魂寻路 - 贴墙惩罚：紧贴方块（三维切比雪夫 1 格）的格单步加价，隔开一整格以上不加价
        //（默认 6，0 = 不惩罚）
        public static final ConfigDouble GO_GHAST_WALL_PENALTY = doubleValue("goGhastWallPenalty")
                .defaultValue(6.0D)
                .range(0.0D, 64.0D)
                .build();

        // 乐魂寻路 - 末端升降权重：每格垂直移动再按"该步离目标的水平距离（封顶 16 格）"加价，
        // 使路线呈"长距离平飞 + 末端集中升降"（默认 0.2，0 = 关闭该机制，高度可在任意位置改变）
        public static final ConfigDouble GO_GHAST_VERT_LATE_WEIGHT = doubleValue("goGhastVertLateWeight")
                .defaultValue(0.2D)
                .range(0.0D, 2.0D)
                .build();

        // 乐魂寻路 - 节点超时：从当前路径节点前往下一节点的限时＝两节点距离 × 此倍率（tick/格）。
        // 超时仍未推进到下一节点（或一直进不了终点的"贴近即到达"圈）→ 放弃当前路线：
        // 自动寻路换目标重新派发，手动寻路从当前位置重算。0 = 不限制
        public static final ConfigDouble GO_GHAST_WAYPOINT_TIMEOUT = doubleValue("goGhastWaypointTimeout")
                .defaultValue(30.0D)
                .range(0.0D, 600.0D)
                .build();

        // 乐魂寻路 - 转向惩罚：路径每折向一次（当前步方向与前一步不同）叠加的软性代价。
        // 恶魂转向要身体朝向平滑收敛（先转后飞），每次折向都有真实的减速与弧线成本；
        // 调高使路线更趋直线、减少折返（默认 0，0 = 不惩罚）
        public static final ConfigDouble GO_GHAST_TURN_PENALTY = doubleValue("goGhastTurnPenalty")
                .defaultValue(0.0D)
                .range(0.0D, 10.0D)
                .build();

        // ===== 行走寻路代价 =====
        // 逐条对应「移动方式 → 代价」，单位＝tick（按原版实测速度折算）；寻路开始时快照一次。
        // 与上方的「乐魂寻路代价」完全独立，互不影响。

        // 行走寻路 - 步行代价：平移 1 格（默认 20/4.317 ≈ 4.633）。
        // 落地（走下悬崖）＝该值＋按 MC 重力模拟出的下落 tick；同层爬出攀爬列＝该值；
        // 攀爬列下移 1 格＝该值＋下落 1 格的 tick
        public static final ConfigDouble GO_WALK_COST = doubleValue("goWalkCost")
                .defaultValue(4.633D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 面对角代价：同层斜走 1 格（默认 4.633×√2 ≈ 6.552）
        public static final ConfigDouble GO_WALK_DIAGONAL_COST = doubleValue("goWalkDiagonalCost")
                .defaultValue(6.552D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 跳上一格代价（默认 4.633＋5 ＝ 9.633）；跳入攀爬列亦按此价
        public static final ConfigDouble GO_JUMP_UP_COST = doubleValue("goJumpUpCost")
                .defaultValue(9.633D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 涉水代价：涉水 1 格（默认 20/2.2 ≈ 9.091）；涉水对角＝该值×√2
        public static final ConfigDouble GO_WATER_COST = doubleValue("goWaterCost")
                .defaultValue(9.091D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 攀爬代价：梯子／藤蔓沿列 1 格（默认 20/2.35 ≈ 8.511）
        public static final ConfigDouble GO_LADDER_COST = doubleValue("goLadderCost")
                .defaultValue(8.511D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 翻出梯顶代价：从梯顶翻出（跳＋侧移，默认 8.511＋4 ＝ 12.511）
        public static final ConfigDouble GO_LADDER_EXIT_COST = doubleValue("goLadderExitCost")
                .defaultValue(12.511D)
                .range(0.1D, 60.0D)
                .build();

        // 行走寻路 - 跑酷跳代价：疾跑跳过缺口（腾空约 12 tick，可覆盖 2~4 格；默认 12）。
        // 调高会让寻路更不愿意跳缺口
        public static final ConfigDouble GO_PARKOUR_COST = doubleValue("goParkourCost")
                .defaultValue(12.0D)
                .range(0.0D, 60.0D)
                .build();

        // 行走寻路 - 疾跑代价：仅作启发值下界与路径时长换算，不参与任何移动方式的边成本
        //（默认 20/5.612 ≈ 3.564）。开启「强制疾跑」时启发值按该值估算
        public static final ConfigDouble GO_SPRINT_COST = doubleValue("goSprintCost")
                .defaultValue(3.564D)
                .range(0.1D, 60.0D)
                .build();

        // 自动寻路 - 最大速度：寻路移动的速度上限（格/秒），超过疾跑全速的值等效不限速
        public static final ConfigDouble GO_MAX_SPEED = doubleValue("goMaxSpeed")
                .defaultValue(5.7D)
                .range(0.5D, 10.0D)
                .build();

        // 自动寻路 - 强制疾跑：始终请求疾跑（等效一直按住 Ctrl），能否真正冲刺由原版条件决定；
        // 关闭时寻路不生成跑酷跳边（完全绕开缺口）
        public static final ConfigBoolean GO_FORCE_SPRINT = bool("goForceSprint")
                .defaultValue(false)
                .build();

        // 自动寻路 - 接管视角：寻路期间把客户端偏航角转向路线方向（只改 yaw，不动俯仰）
        public static final ConfigBoolean GO_TAKEOVER_VIEW = bool("goTakeoverView")
                .defaultValue(false)
                .build();

        // 自动寻路 - 角度偏转：接管视角时在路线方向上附加的偏航角偏移（度，整数，0 = 正对路线方向；
        // 跑酷起跳的瞬间会临时归零以保证起跳朝向与疾跑）
        public static final ConfigInteger GO_VIEW_OFFSET = integer("goViewOffset")
                .defaultValue(0)
                .range(-180, 180)
                .build();

        // 自动寻路 - 偏离判停：寻路期间持续检查玩家到剩余路径的距离，超过阈值立即停止任务
        public static final ConfigBoolean GO_DEVIATION_STOP = bool("goDeviationStop")
                .defaultValue(true)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 自动寻路 - 偏离阈值：触发判停的距离（格，整数）。着地/入水比三维距离；
        // 外力腾空（被击退/冲走/失足）只比水平距离；自主跳跃（跑酷/跳上/出水跳）
        // 的空中阶段放行
        public static final ConfigInteger GO_DEVIATION_DISTANCE = integer("goDeviationDistance")
                .defaultValue(1)
                .range(1, 16)
                .build();

        // 自动寻路 - 节点超时（行走）：从当前路径节点前往下一节点的限时＝两节点距离 × 此倍率
        //（tick/格）。超时仍未推进到下一节点 → 放弃当前路线：自动寻路换目标重新派发，
        // 手动寻路从当前位置重算。0 = 不限制。
        // 容器的换料/补货暂停不计时（界面关闭后重新获得完整限时）。
        // 与「自动寻路 - 最大速度」相关：调低最大速度会成比例拉长每格所需 tick，倍率偏小会误判超时
        public static final ConfigDouble GO_WAYPOINT_TIMEOUT = doubleValue("goWaypointTimeout")
                .defaultValue(30.0D)
                .range(0.0D, 600.0D)
                .build();

    }

    public static class Mine {
        // 选区类型
        public static final ConfigOptionList MINE_SELECTION_TYPE = optionList("mineSelectionType")
                .defaultValue(SelectionType.LITEMATICA_SELECTION)
                .build();

        // 挖掘模式限制器
        public static final ConfigOptionList EXCAVATE_LIMITER = optionList("excavateLimiter")
                .defaultValue(ExcavateListMode.CUSTOM)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 挖掘模式限制
        public static final ConfigOptionList EXCAVATE_LIMIT = optionList("excavateLimit")
                .defaultValue(UsageRestriction.ListType.NONE)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 挖掘白名单
        public static final ConfigStringList EXCAVATE_WHITELIST = stringList("excavateWhitelist")
                .build();

        // 挖掘黑名单
        public static final ConfigStringList EXCAVATE_BLACKLIST = stringList("excavateBlacklist")
                .build();

        public static final ConfigInteger BREAK_INTERVAL = integer("breakInterval")
                .defaultValue(1)
                .range(0, 20)
                .build();

        public static final ConfigInteger BREAK_BLOCKS_PER_TICK = integer("breakBlocksPerTick")
                .defaultValue(1)
                .range(0, 256)
                .build();

        // 并行破坏（一次扫描后按距离由近到远同时破坏多个方块）
        public static final ConfigBoolean BREAK_PARALLEL = bool("breakParallel")
                .defaultValue(false)
                .build();

    }

    /**
     * 破坏目录：方块破坏通道与破坏规则（数据包破坏、纱幕秒破、延迟破坏、防流体/防支撑、
     * 破坏限制规则、破坏冷却、进度阈值、非阻塞型挖掘），以及打印机的破坏重放三开关
     * （破坏错误/多余/错误状态方块）。上游原本为独立「破坏方块」目录，二改合并进
     * 「挖掘」后拆回——破坏通道（MixinMultiPlayerGameMode）同时服务于打印破坏重放
     * 与即时挖掘，这些是通道级配置；「挖掘」目录只保留即时挖掘自身的选区/限制/节奏。
     */
    public static class Break {
        // 使用数据包破坏
        public static final ConfigBoolean BREAK_USE_PACKET = bool("breakUsePacket")
                .defaultValue(false)
                .build();

        // 破坏音效（破坏通道共用：打印破坏重放与即时挖掘均经此通道）
        public static final ConfigBoolean BREAK_SOUND = bool("breakSound")
                .defaultValue(true)
                .build();

        public static final ConfigInteger BREAK_PROGRESS_THRESHOLD = integer("breakProgressThreshold")
                .defaultValue(100)
                .range(70, 100)
                .build();

        public static final ConfigInteger BREAK_COOLDOWN = integer("breakCooldown")
                .defaultValue(3)
                .range(0, 64)
                .build();

        public static final ConfigBoolean BREAK_CHECK_HARDNESS = bool("breakCheckHardness")
                .defaultValue(true)
                .build();

        // 纱幕-开关：手持 momo:shamak 附魔工具时，列表内的方块同一游戏刻同时发送开始+结束挖掘包（同 tick 秒破）
        // 无需开启打印机：手动挖掘（原版 startDestroyBlock/continueDestroyBlock 注入）同样生效，自动适配 Tweakeroo 自动切换工具
        public static final ConfigBoolean BREAK_INSTANT_MINE = bool("breakVeilToggle")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 纱幕-列表：处于列表内的方块才触发同 tick 同时发包挖掘开始与结束的逻辑
        public static final ConfigStringList BREAK_INSTANT_MINE_LIST = stringList("breakVeilList")
                .build();

        // 延迟破坏（用于同 tick 秒破）
        public static final ConfigBoolean BREAK_USE_DELAYED_DESTROY = bool("breakUseDelayedDestroy")
                .defaultValue(false)
                .build();

        // 防流体挖掘：待挖方块的上、东、西、北、南侧存在目标流体时不挖；六面模式额外检查下侧
        public static final ConfigBoolean BREAK_AVOID_FLUID = bool("breakAvoidFluid")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        public static final ConfigStringList BREAK_FLUID_LIST = stringList("breakFluidList")
                .defaultValue(Blocks.WATER, Blocks.LAVA)
                .build();

        public static final ConfigOptionList BREAK_FLUID_STRATEGY = optionList("breakFluidStrategy")
                .defaultValue(FluidAvoidStrategyType.FIVE_FACES)
                .build();

        // 防支撑破坏：待挖方块正上方是沙子、沙砾、混凝土粉末、铁砧、龙蛋等重力方块时不挖该方块
        public static final ConfigBoolean BREAK_AVOID_SUPPORT = bool("breakAvoidSupport")
                .defaultValue(false)
                .build();

        // 非阻塞型挖掘：玩家手动挖掘（按住左键）时打印机暂停挖掘并让出破坏状态，玩家结束后自动恢复
        public static final ConfigBoolean BREAK_NON_BLOCKING = bool("breakNonBlocking")
                .defaultValue(false)
                .build();

        // 破坏限制规则来源
        public static final ConfigOptionList BREAK_LIMITER = optionList("breakLimiter")
                .defaultValue(ExcavateListMode.CUSTOM)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 破坏限制模式
        public static final ConfigOptionList BREAK_LIMIT = optionList("breakLimit")
                .defaultValue(UsageRestriction.ListType.NONE)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 破坏白名单
        public static final ConfigStringList BREAK_WHITELIST = stringList("breakWhitelist")
                .build();

        // 破坏黑名单
        public static final ConfigStringList BREAK_BLACKLIST = stringList("breakBlacklist")
                .build();

        // 破坏错误方块
        public static final ConfigBoolean BREAK_WRONG_BLOCK = bool("printBreakWrongBlock")
                .defaultValue(false)
                .build();

        // 破坏多余方块
        public static final ConfigBoolean BREAK_EXTRA_BLOCK = bool("printBreakExtraBlock")
                .defaultValue(false)
                .build();

        public static final ConfigBoolean BREAK_AUTO_TOOL = bool("breakAutoTool")
                .defaultValue(false)
                .build();

        // 破坏错误状态方块（实验性）
        public static final ConfigBoolean BREAK_WRONG_STATE_BLOCK = bool("printBreakWrongStateBlock")
                .defaultValue(false)
                .build();

    }

    public static class Bedrock {
        // 方块名单：允许内置破基岩引擎破坏的方块。
        // 支持中文名/拼音/注册路径/完整 ID/#标签（匹配逻辑与"防流体列表"等同款 PinYinSearchUtils.matchName）。
        public static final ConfigStringList BEDROCK_BLOCK_LIST = stringList("bedrockBlockList")
                .defaultValue(Blocks.BEDROCK)
                .addValueChangeListener(config -> me.aleksilassila.litematica.printer.InitHandler.stopBedrockEngine())
                .build();

        public static final ConfigInteger BEDROCK_INTERVAL = integer("bedrockInterval")
                .defaultValue(1).range(1, 20)
                .build();
        public static final ConfigInteger BEDROCK_BLOCKS_PER_TICK = integer("bedrockBlocksPerTick")
                .defaultValue(6).range(1, 16)
                .build();
        public static final ConfigBoolean BEDROCK_EXTERNAL_MINER = bool("bedrockExternalMiner")
                .defaultValue(false)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .addValueChangeListener(config -> me.aleksilassila.litematica.printer.InitHandler.stopBedrockEngine())
                .build();
        public static final ConfigBoolean BEDROCK_ALLOW_SIDE = bool("bedrockAllowSide")
                .defaultValue(true)
                .addValueChangeListener(config -> me.aleksilassila.litematica.printer.InitHandler.stopBedrockEngine())
                .build();
        public static final ConfigBoolean BEDROCK_MULTIPLAYER_ADAPTIVE = bool("bedrockMultiplayerAdaptive")
                .defaultValue(true)
                .build();

        // 并行任务数：引擎同时处理的破坏任务上限（原 bedrockminer limitMax）。
        // 默认 2→4（并行化阶段 3）：每块基岩有 ~3gt 不可压缩的物理等待（红石传播+活塞推出动画），
        // 只能靠多任务并行重叠摊薄——2 个任务叠不满等待窗口，吞吐被物理延迟锁死。
        public static final ConfigInteger BEDROCK_LIMIT_MAX = integer("bedrockLimitMax")
                .defaultValue(4)
                .range(1, 16)
                .build();

    }

    public static class Fill {
        // 选区类型
        public static final ConfigOptionList FILL_SELECTION_TYPE = optionList("fillSelectionType")
                .defaultValue(SelectionType.LITEMATICA_SELECTION)
                .build();

        // 填充方块模式
        public static final ConfigOptionList FILL_BLOCK_MODE = optionList("fillBlockMode")
                .defaultValue(FillBlockModeType.BLOCKLIST)
                .addValueChangeListener(config -> ConfigUi.refresh())
                .build();

        // 填充方块名单
        public static final ConfigStringList FILL_BLOCK_LIST = stringList("fillBlockList")
                .defaultValue(Blocks.COBBLESTONE)
                .build();

        // 模式朝向
        public static final ConfigOptionList FILL_BLOCK_FACING = optionList("fillModeFacing")
                .defaultValue(FillModeFacingType.NONE)
                .build();

    }

    public static class Fluid {

        // 选区类型
        public static final ConfigOptionList FLUID_SELECTION_TYPE = optionList("fluidSelectionType")
                .defaultValue(SelectionType.LITEMATICA_SELECTION)
                .build();

        // 选区接触方块计入范围：开启后，不在选区内但与选区方块接触（相邻）的方块也算入工作范围
        public static final ConfigBoolean FLUID_INCLUDE_TOUCHING = bool("fluidIncludeTouchingSelection")
                .defaultValue(false)
                .build();

        // 填充流动液体
        public static final ConfigBoolean FILL_FLOWING_FLUID = bool("fluidModeFillFlowing")
                .defaultValue(true)
                .build();

        // 方块名单
        public static final ConfigStringList FLUID_REPLACE_BLOCK_LIST = stringList("fluidReplaceBlockList")
                .defaultValue(Blocks.SAND)
                .build();

        // 液体名单
        public static final ConfigStringList FLUID_LIST = stringList("fluidList")
                .defaultValue(Blocks.WATER, Blocks.LAVA)
                .build();

        // 清除含水方块：排流体目标若是含水方块（楼梯/台阶等），先自动破坏该方块再排水
        public static final ConfigBoolean FLUID_CLEAR_WATERLOGGED = bool("fluidClearWaterlogged")
                .defaultValue(false)
                .build();

    }

    public static class Hotkeys {
        // 打开设置菜单
        public static final ConfigHotkey OPEN_SCREEN = hotkey("openScreen")
                .defaultStorageString("Z,Y")
                .build();

        // 关闭全部模式
        public static final ConfigHotkey CLOSE_ALL_MODE = hotkey("closeAllMode")
                .defaultStorageString("LEFT_CONTROL,G")
                .build();

        // 工作开关快捷键：切换「工作开关」
        public static final ConfigHotkey WORK_SWITCH_HOTKEY = hotkey("workingSwitchHotkey")
                .defaultStorageString("CAPS_LOCK")
                .keybindSettings(KeybindSettings.PRESS_ALLOWEXTRA_EMPTY)
                .keybindCallback((action, key) -> toggleWithNotify(Core.WORK_SWITCH))
                .build();

        // 打印开关快捷键
        public static final ConfigHotkey PRINT_HOTKEY = hotkey("printHotkey")
                .setVisible(isMulti) // 仅多模式时显示
                .keybindCallback((action, key) -> toggleWithNotify(Core.PRINT))
                .build();

        // 挖掘开关快捷键
        public static final ConfigHotkey MINE_HOTKEY = hotkey("mineHotkey")
                .setVisible(isMulti) // 仅多模式时显示
                .keybindCallback((action, key) -> toggleWithNotify(Core.MINE))
                .build();

        // 填充开关快捷键
        public static final ConfigHotkey FILL_HOTKEY = hotkey("fillHotkey")
                .setVisible(isMulti) // 仅多模式时显示
                .keybindCallback((action, key) -> toggleWithNotify(Core.FILL))
                .build();

        // 排流体开关快捷键
        public static final ConfigHotkey FLUID_HOTKEY = hotkey("fluidHotkey")
                .setVisible(isMulti) // 仅多模式时显示
                .keybindCallback((action, key) -> toggleWithNotify(Core.FLUID))
                .build();

        // 破冰放水快捷键
        public static final ConfigHotkey PRINT_ICE_FOR_WATER_HOTKEY = hotkey("printIceForWaterHotkey")
                .keybindCallback((action, key) -> toggleWithNotify(Print.PRINT_ICE_FOR_WATER))
                .build();

        // 扫描自动寻路快捷键：切换「寻路-扫描自动寻路」
        public static final ConfigHotkey SCAN_AUTOWALK_HOTKEY = hotkey("scanAutoWalkHotkey")
                .keybindCallback((action, key) -> toggleWithNotify(Go.PRINT_SCAN_AUTOWALK))
                .build();

        // 背包自动处理快捷键：一键切换自动丢弃/自动装盒
        public static final ConfigHotkey AUTO_MANAGE_INVENTORY_HOTKEY = hotkey("autoManageInventoryHotkey")
                .keybindCallback((action, key) -> toggleWithNotify(Special.AUTO_MANAGE_INVENTORY))
                .build();

        public static final ConfigHotkey AUTO_SNEAK_WALK_HOTKEY = hotkey("autoSneakWalkHotkey")
                .defaultStorageString("")
                .keybindSettings(KeybindSettings.PRESS_ALLOWEXTRA_EMPTY)
                .keybindCallback((action, key) -> toggleWithNotify(Special.AUTO_SNEAK_WALK))
                .build();

        // 云仓库取货数量调整（按住 + 滚轮调整）
        public static final ConfigHotkey REFILL_AMOUNT_ADJUST = hotkey("refillAmountAdjust")
                .defaultStorageString("LEFT_SHIFT,B")
                .setVisible(isLoadCloudStoreLoaded) // 仅云仓库 Mod 加载时显示
                .build();

        // 切换模式
        public static final ConfigHotkey SWITCH_PRINTER_MODE = hotkey("switchPrinterMode")
                .bindConfig(Core.WORK_MODE_TYPE)
                .setVisible(isSingle) // 仅单模式时显示
                .build();

        // 破基岩
        public static final ConfigBooleanHotkeyed BEDROCK = booleanHotkey("bedrock")
                .defaultValue(false)
                .setVisible(isMulti) // 仅多模式时显示
                .build();

        // 同步容器热键
        public static final ConfigHotkey SYNC_INVENTORY = hotkey("syncInventory")
                .build();

        public static final ConfigHotkey HUD_DRAG = hotkey("hudDrag")
                .defaultStorageString("F9")
                .build();

    }

    @Override
    public void load() {
        ConfigLoadGuard.beginLoad();
        try {
            File settingFile = new File(FILE_PATH);
            if (settingFile.isFile() && settingFile.exists()) {
                //#if MC >= 12111
                JsonElement jsonElement = JsonUtils.parseJsonFile(settingFile.toPath());
                //#else
                //$$ JsonElement jsonElement = JsonUtils.parseJsonFile(settingFile);
                //#endif
                if (jsonElement != null && jsonElement.isJsonObject()) {
                    JsonObject obj = jsonElement.getAsJsonObject();
                    migrateSplitHotkeyBooleans(obj);
                    ConfigUtils.readConfigBase(obj, Reference.MOD_ID, OPTIONS);
                    // 启动清理：配置项被移除后其键会残留在文件里，发现遗留键则重写一次配置
                    if (hasUnknownConfigKeys(obj)) {
                        save();
                    }
                }
            }
        } finally {
            ConfigLoadGuard.endLoad();
        }
    }

    /**
     * 当前已注册配置项在配置文件中占用的键名集合。
     * 复用配置的序列化逻辑反推，避免手工维护键名清单导致误删。
     */
    private static Set<String> registeredConfigKeys() {
        JsonObject tempRoot = new JsonObject();
        ConfigUtils.writeConfigBase(tempRoot, Reference.MOD_ID, OPTIONS);
        if (!(tempRoot.get(Reference.MOD_ID) instanceof JsonObject tempMod)) {
            return Set.of();
        }
        return new HashSet<>(tempMod.keySet());
    }

    /**
     * 配置文件中是否存在已被移除的配置项遗留的无用键。
     * 已注册键集合为空时返回 false，避免异常情况下清空用户配置。
     */
    private static boolean hasUnknownConfigKeys(JsonObject configRoot) {
        if (!(configRoot.get(Reference.MOD_ID) instanceof JsonObject modObject)) {
            return false;
        }
        Set<String> registeredKeys = registeredConfigKeys();
        if (registeredKeys.isEmpty()) {
            return false;
        }
        for (String key : modObject.keySet()) {
            if (!registeredKeys.contains(key)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void save() {
        if ((CONFIG_DIR.exists() && CONFIG_DIR.isDirectory()) || CONFIG_DIR.mkdirs()) {
            JsonObject configRoot = new JsonObject();
            ConfigUtils.writeConfigBase(configRoot, Reference.MOD_ID, OPTIONS);
            //#if MC >= 12111
            JsonUtils.writeJsonToFile(configRoot, new File(FILE_PATH).toPath());
            //#else
            //$$ JsonUtils.writeJsonToFile(configRoot, new File(FILE_PATH));
            //#endif
        }
    }

    /**
     * 兼容迁移：旧的「布尔值+快捷键」复合配置存为 {enabled: bool, hotkey: {keys: "..."}}，
     * 拆分后布尔为标量、快捷键独立成 key+"Hotkey" 条目。读配置前把旧结构拆开，
     * 保留用户已有的开关状态与键位绑定。
     */
    private static void migrateSplitHotkeyBooleans(JsonObject obj) {
        if (!(obj.get(Reference.MOD_ID) instanceof JsonObject mod)) {
            return;
        }
        for (String key : List.of("workingSwitch", "print", "mine", "fill", "fluid", "printIceForWater")) {
            if (!(mod.get(key) instanceof JsonObject old) || !old.has("enabled")) {
                continue;
            }
            mod.addProperty(key, old.get("enabled").getAsBoolean());
            if (old.has("hotkey")) {
                mod.add(key + "Hotkey", old.get("hotkey"));
            }
        }
    }

    /** 复合开关拆分后的快捷键回调：切换对应布尔值并显示开关提示（与原复合开关行为一致） */
    private static boolean toggleWithNotify(ConfigBoolean config) {
        config.toggleBooleanValue();
        boolean newValue = config.getBooleanValue();
        String pre = newValue ? GuiBase.TXT_GREEN : GuiBase.TXT_RED;
        I18n statusI18n = newValue ? I18n.MESSAGE_VALUE_ON : I18n.MESSAGE_VALUE_OFF;
        MutableComponent message = I18n.MESSAGE_TOGGLED.getName(
                config.getPrettyName(),
                pre + statusI18n.getName().getString() + GuiBase.TXT_RST
        );
        MessageUtils.setOverlayMessage(message);
        return true;
    }

    public static void init() {
        Configs.INSTANCE.load();
        ConfigManager.getInstance().registerConfigHandler(Reference.MOD_ID, Configs.INSTANCE);
        InputEventHandler.getKeybindManager().registerKeybindProvider(InputHandler.getInstance());
        InputEventHandler.getInputManager().registerKeyboardInputHandler(InputHandler.getInstance());
        //#if MC > 12006
        fi.dy.masa.malilib.registry.Registry.CONFIG_SCREEN.registerConfigScreenFactory(
                new fi.dy.masa.malilib.util.data.ModInfo(Reference.MOD_ID, Reference.MOD_NAME, ConfigUi::new)
        );
        //#endif
    }
}

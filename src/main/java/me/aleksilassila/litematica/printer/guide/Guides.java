package me.aleksilassila.litematica.printer.guide;

import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.guides.*;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class Guides {
    public static final Guides INSTANCE = new Guides();
    private final List<GuideRegistration> registrations = new ArrayList<>();
    // 方案四：方块运行时类 -> 按序匹配的注册表（注册列表静态，缓存恒正确）
    private final Map<Class<?>, List<GuideRegistration>> dispatchCache = new HashMap<>();

    private Guides() {
        // ============================================================
        // 水源/岩浆源/含水方块规则（优先级高于 SkipGuide，避免被 LiquidBlock 跳过）
        // ============================================================
        register(WaterGuide.class);
        register(LavaGuide.class);

        // ============================================================
        // 跳过指南（对无需放置的方块直接跳过，优先级低于 WaterGuide）
        // ============================================================
        register(SkipGuide.class,
                LiquidBlock.class,
                BubbleColumnBlock.class
        );

        // 睡莲（放置在水面上）
        register(LilyPadGuide.class, WaterlilyBlock.class);

        // 火把
        register(TorchGuide.class,
                //#if MC > 12002
                BaseTorchBlock.class
                //#else
                //$$ TorchBlock.class
                //#endif
        );

        // 紫水晶芽
        register(AmethystGuide.class, AmethystClusterBlock.class);

        // 花
        register(FlowerGuide.class, FlowerBlock.class);

        // 台阶
        register(SlabGuide.class, SlabBlock.class);

        // 楼梯
        register(StairGuide.class, StairBlock.class);

        // 活板门
        register(TrapDoorGuide.class, TrapDoorBlock.class);

        // 门
        register(DoorGuide.class, DoorBlock.class);

        // 栅栏门
        register(FenceGateGuide.class, FenceGateBlock.class);

        // 床
        register(BedGuide.class, BedBlock.class);

        // 钟
        register(BellGuide.class, BellBlock.class);

        // 侦测器
        register(ObserverGuide.class, ObserverBlock.class);

        // 活塞
        register(PistonGuide.class, PistonBaseBlock.class);

        // 箱子
        register(ChestGuide.class, ChestBlock.class, TrappedChestBlock.class);

        // 告示牌
        register(SignGuide.class,
                StandingSignBlock.class,
                WallSignBlock.class
                //#if MC >= 12002
                , WallHangingSignBlock.class
                , CeilingHangingSignBlock.class
                //#endif
        );

        // 旗帜
        register(BannerGuide.class, AbstractBannerBlock.class);

        // 头颅
        register(SkullGuide.class, SkullBlock.class, WallSkullBlock.class);

        // 下界传送门
        register(NetherPortalGuide.class, NetherPortalBlock.class);

        // 梯子
        register(LadderGuide.class, LadderBlock.class);

        // 灯笼
        register(LanternGuide.class, LanternBlock.class);

        // 末地烛/避雷针
        register(RodGuide.class, RodBlock.class);

        // 漏斗
        register(HopperGuide.class, HopperBlock.class);

        // 铁砧
        register(AnvilGuide.class, AnvilBlock.class);

        // 去皮原木
        register(StripLogGuide.class, RotatedPillarBlock.class);

        // 可可豆
        register(CocoaGuide.class, CocoaBlock.class);

        // 绊线钩
        register(TripWireHookGuide.class, TripWireHookBlock.class);

        // 铁轨
        register(RailGuide.class, BaseRailBlock.class);

        // 合成器（MC 1.21+）
        //#if MC >= 12003
        register(CrafterGuide.class, CrafterBlock.class);
        //#endif

        // ============================================================
        // 交互指南（WRONG_STATE 处理为主）
        // ============================================================

        // 蜡烛（添加/点燃/熄灭）
        register(CandleGuide.class, CandleBlock.class);

        // 海泡菜
        register(SeaPickleGuide.class, SeaPickleBlock.class);

        // 海龟蛋（叠加放置）
        register(TurtleEggGuide.class, TurtleEggBlock.class);

        // 红石中继器（延迟调整）
        register(RepeaterGuide.class, RepeaterBlock.class);

        // 红石比较器（模式切换）
        register(ComparatorGuide.class, net.minecraft.world.level.block.ComparatorBlock.class);

        // 红石线（点状/十字形）
        register(RedstoneWireGuide.class, RedStoneWireBlock.class);

        // 拉杆
        register(LeverGuide.class, LeverBlock.class);

        // 篝火
        register(CampfireGuide.class, CampfireBlock.class);

        // 农作物（骨粉催熟）
        register(CropsGuide.class,
                AttachedStemBlock.class, StemBlock.class, CropBlock.class, BeetrootBlock.class);

        // 音符盒（调音）
        register(NoteBlockGuide.class, NoteBlock.class);

        // 雪层（叠加）
        register(SnowGuide.class, SnowLayerBlock.class);

        // 末地传送门框架（嵌入末影之眼）
        register(EndPortalFrameGuide.class, EndPortalFrameBlock.class);

        // 阳光探测器（反转切换）
        register(DaylightDetectorGuide.class, DaylightDetectorBlock.class);

        // 花簇（MC 1.19.4+）
        //#if MC >= 11904
        register(FlowerBedGuide.class,
                //#if MC >= 12105
                FlowerBedBlock.class
                //#else
                //$$ PinkPetalsBlock.class
                //#endif
        );
        //#endif

        // 藤蔓/发光地衣
        register(VineGuide.class, VineBlock.class, GlowLichenBlock.class);

        // 火/灵魂火
        register(FireGuide.class, FireBlock.class, SoulFireBlock.class);

        // 炼药锅
        register(CauldronGuide.class,
                CauldronBlock.class, LavaCauldronBlock.class, LayeredCauldronBlock.class);

        // 堆肥桶
        register(ComposterGuide.class, ComposterBlock.class);

        // ============================================================
        // 混合指南（放置 + 交互 + 破坏）
        // ============================================================

        // 耕地/土径
        //#if MC >= 260300
        //$$ register(SoilGuide.class, FarmlandBlock.class, PathBlock.class);
        //#else
        register(SoilGuide.class, FarmBlock.class, DirtPathBlock.class);
        //#endif

        // 花盆
        register(FlowerPotGuide.class, FlowerPotBlock.class);

        // 攀爬植物（洞穴藤蔓/垂泪藤/缠怨藤/大垂叶茎）
        register(ClimbingPlantGuide.class,
                BigDripleafStemBlock.class,
                CaveVinesBlock.class, CaveVinesPlantBlock.class,
                WeepingVinesBlock.class, WeepingVinesPlantBlock.class,
                TwistingVinesBlock.class, TwistingVinesPlantBlock.class);

        // 代替放置（按"代替列表"目标方块接管，默认含死珊瑚→活珊瑚映射）
        register(SubstituteGuide.class);

        // ============================================================
        // 默认指南（最低优先级，兜底所有未被上面接管的方块）
        // ============================================================
        register(DefaultGuide.class);
    }

    @SafeVarargs
    public final void register(Class<? extends Guide> guideClass, Class<? extends Block>... supportedBlocks) {
        registrations.add(new GuideRegistration(guideClass, supportedBlocks));
    }

    public final Optional<Action> buildAction(SchematicBlockContext context) {
        BlockMatchResult blockMatchResult = BlockMatchResult.compare(context);
        // 方案四：按方块运行时类缓存匹配到的注册表（注册表静态，缓存恒正确），
        // 消除每个候选格的 ~50 次线性 isInstance 扫描
        Class<?> blockClass = context.requiredState.getBlock().getClass();
        List<GuideRegistration> matches = this.dispatchCache.get(blockClass);
        if (matches == null) {
            matches = new ArrayList<>();
            Block block = context.requiredState.getBlock();
            for (GuideRegistration registration : this.registrations) {
                if (registration.matches(block)) {
                    matches.add(registration);
                }
            }
            this.dispatchCache.put(blockClass, matches);
        }
        for (GuideRegistration registration : matches) {
            Guide guide = registration.create(context);
            if (guide == null) {
                continue;
            }
            if (!guide.canExecute()) {
                continue;
            }
            Result result = guide.buildAction(blockMatchResult);
            if (result.hasAction()) {
                return result.toOptional();
            }
            if (result.skipOtherGuide()) {
                break;
            }
        }
        return Optional.empty();
    }

    @SuppressWarnings("ClassCanBeRecord")
    private static class GuideRegistration {
        private final Class<? extends Guide> guideClass;
        private final MethodHandle constructor;
        public final Class<? extends Block>[] blockClass;

        public GuideRegistration(Class<? extends Guide> guideClass, Class<? extends Block>[] blockClass) {
            try {
                Constructor<? extends Guide> ctor = guideClass.getConstructor(SchematicBlockContext.class);
                // 方案四：方法句柄替代反射 newInstance（JIT 可内联，热路径零反射开销）
                this.constructor = MethodHandles.lookup().unreflectConstructor(ctor)
                        .asType(MethodType.methodType(Guide.class, SchematicBlockContext.class));
            } catch (NoSuchMethodException | IllegalAccessException e) {
                throw new IllegalArgumentException("Guide must expose a SchematicBlockContext constructor: "
                        + guideClass.getName(), e);
            }
            this.guideClass = guideClass;
            this.blockClass = blockClass;
        }

        @Nullable
        public Guide create(SchematicBlockContext context) {
            try {
                return (Guide) this.constructor.invokeExact(context);
            } catch (Throwable exception) {
                Reference.LOGGER.error("Failed to create printer guide {}", guideName(), exception);
                return null;
            }
        }

        public boolean matches(Block block) {
            if (this.blockClass.length == 0) {
                return true;
            }
            for (Class<? extends Block> clazz : this.blockClass) {
                if (clazz.isInstance(block)) {
                    return true;
                }
            }
            return false;
        }

        public String guideName() {
            return this.guideClass.getName();
        }
    }
}

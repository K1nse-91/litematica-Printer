package me.aleksilassila.litematica.printer.handler;

import com.google.common.collect.ImmutableList;
import lombok.Getter;
import lombok.Setter;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.handler.handlers.*;
import me.aleksilassila.litematica.printer.go.GhastFlyer;
import me.aleksilassila.litematica.printer.go.GoManager;
import me.aleksilassila.litematica.printer.guide.guides.ChestGuide;
import me.aleksilassila.litematica.printer.guide.guides.ShulkerPlacementGuard;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.PrintTaskController;
import me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils;
import me.aleksilassila.litematica.printer.printer.zxy.utils.ZxyUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public class ClientPlayerTickManager {
    public static final Minecraft mc = Minecraft.getInstance();

    public static final GuiHandler GUI = new GuiHandler();
    public static final PrintHandler PRINT = new PrintHandler();
    public static final FillHandler FILL = new FillHandler();
    public static final MineHandler MINE = new MineHandler();
    public static final FluidHandler FLUID = new FluidHandler();
    public static final BedrockHandler BEDROCK = new BedrockHandler();

    @Getter
    @Setter
    private static int packetTick;
    @Getter
    private static long currentHandlerTime;

    /** 上一次客户端 tick 所在维度：检测"同一连接内换维度"（不触发 Connection.disconnect） */
    private static ResourceKey<Level> lastDimension;

    /**
     * 换维度（或断线重进）时复位全部按坐标记账的运行时状态。
     * MC 换维度不触发 Connection.disconnect，破坏队列/发包簿记/寻路状态若不清理，
     * 会带着旧维度的坐标到新维度执行（把新维度同坐标的地形当原理图破坏）。
     * 须在 LocalPlayer.tick 顶部调用（打印循环可能被旧破坏队列挂起，检测不能放在 tick() 内部）。
     */
    public static void checkDimensionChange(@Nullable ClientLevel level) {
        ResourceKey<Level> dim = level == null ? null : level.dimension();
        if (dim == null ? lastDimension == null : dim.equals(lastDimension)) {
            return;
        }
        lastDimension = dim;
        resetRuntimeState();
    }

    /** 统一复位：破坏队列 / 打印状态机 / 快速重试与确认簿记 / 潜影盒守卫 / 寻路与乐魂飞行 / 动作队列 / 破基岩引擎 / 容器同步状态机 */
    public static void resetRuntimeState() {
        me.aleksilassila.litematica.printer.utils.AutoSneakWalkController.reset();
        MINE.resetTrenchRuntime();
        me.aleksilassila.litematica.printer.printer.FluidPourTracker.clear();
        PrintTaskController.INSTANCE.reset();
        BreakUtils.INSTANCE.resetRuntime();
        me.aleksilassila.litematica.printer.InitHandler.stopBedrockEngine();
        ActionManager.INSTANCE.resetRuntime();
        me.aleksilassila.litematica.printer.printer.entity.EntityPrintController.INSTANCE.reset();
        PRINT.resetFastRetry();
        GUI.resetHud();
        FILL.resetAquaticRuntime();
        ShulkerPlacementGuard.INSTANCE.reset();
        GhastFlyer.resetRuntime();
        GoManager.INSTANCE.stop(null);
        me.aleksilassila.litematica.printer.go.AutoTrenchController.INSTANCE.resetRuntime();
        ChestGuide.resetPending();
        InventoryUtils.resetRuntimeState();
        me.aleksilassila.litematica.printer.utils.AutoInventoryController.INSTANCE.reset();
        me.aleksilassila.litematica.printer.utils.TakeItOutCompat.reset();
        ZxyUtils.reset();
    }

    // 顺序即优先级。MINE 必须排在 FLUID 之前：
    // FluidHandler 每次执行都会抢主手切到填充物、并让 ActionManager 进入"等视角"等待态，
    // 而本循环在轮到下一个处理器前会因 needWaitModifyLook 直接 return。
    // FLUID 排在前面时，MINE 每 tick 都在轮到它之前被顶掉，永远走不到
    // BreakUtils.trySwitchToEffectiveTool → Tweakeroo 自动换工具不被触发、挖掘也被饿死。
    // 让 MINE 先跑：挖掘用当前主手（工具）正常进行，FLUID 再切回填充物并排队，
    // 其放置包在下一 tick 开头送达时手上仍是填充物，两者互不打架。
    // BEDROCK（缝合改动）前移到 PRINT 之前：喂队只做扫描+入队、不发交互包，
    // 排链尾时混合模式下喂队吞吐被前面的处理器成比例饿死。
    public static final ImmutableList<ClientPlayerTickHandler> VALUES = ImmutableList.of(
            GUI, BEDROCK, PRINT, FILL, MINE, FLUID
    );

    public static void tick() {
        // 自动寻路独立于打印处理器：即使打印繁忙/界面打开也照常驱动（输入覆写内部有屏幕判断）
        me.aleksilassila.litematica.printer.go.GoManager.INSTANCE.tick();
        // 扫描自动寻路：派发/监控自动目标（依赖 GoManager 的驱动状态，须在其后）
        me.aleksilassila.litematica.printer.go.AutoWalkScanner.INSTANCE.tick();
        // 自动挖沟巡逻与搭桥：基于两点选区逐层下推并控制搭桥/停步
        me.aleksilassila.litematica.printer.go.AutoTrenchController.INSTANCE.tick();

        // 暴饮暴食进食中：打印/挖掘等 handler 全部让路（switchItem 仍照常驱动快捷潜影盒取食）
        if (me.aleksilassila.litematica.printer.utils.AutoInventoryController.INSTANCE.tickPendingPacking()
                || InventoryUtils.isOpenHandler || InventoryUtils.switchItem() || BreakUtils.INSTANCE.isNeedHandle()
                || me.aleksilassila.litematica.printer.utils.EatUtils.isBusy()) {
            return;
        }
        
        // 检查是否需要等待视角修改
        // 缝合改动（P5 链级停扫）：破基岩引擎的转头走同一 ActionManager 通道，
        // sendQueue 等待服务端视角确认时原实现整链 return——链尾的破基岩喂队被
        // 自己的转头饿死（实测 03:42:14 整窗停扫：bedrock 汇总行跳号 + GUI 行数骤降）。
        // 等视角期间仅放行破基岩喂队（喂队只做扫描+入队，不发交互包），其余处理器照旧让路。
        if (ActionManager.INSTANCE.sendQueue(mc.player).isWaiting()) {
            if (!InventoryUtils.isOpenHandler && !BreakUtils.INSTANCE.isNeedHandle()) {
                BEDROCK.tick();
            }
            return;
        }

        // 延迟检查
        if (Configs.Core.LAG_CHECK.getBooleanValue()) {
            if (packetTick > Configs.Core.LAG_CHECK_MAX.getIntegerValue()) {
                return;
            }
            packetTick++;
        }

        // 遍历所有处理器执行tick逻辑
        for (ClientPlayerTickHandler handler : VALUES) {
            // 非GUI处理器需要进行二次迭代检查，避免资源抢占问题
            if (!(handler instanceof GuiHandler)) {
                if (InventoryUtils.isOpenHandler || InventoryUtils.switchItem() || BreakUtils.INSTANCE.isNeedHandle()) {
                    return;
                }
                // 有任务需要修改视角时强制退出
                // 缝合改动（P5）：破基岩喂队豁免——引擎转头经同一通道置位本标志时，
                // 喂队不该被自己的转头饿死（喂队不发交互包，与视角等待无冲突）
                if (ActionManager.INSTANCE.needWaitModifyLook && !(handler instanceof BedrockHandler)) {
                    return;
                }
            }
            handler.tick();
        }
        me.aleksilassila.litematica.printer.utils.AutoInventoryController.INSTANCE.tick();
    }

    public static void updateTickHandlerTime() {
        currentHandlerTime++;
    }
}

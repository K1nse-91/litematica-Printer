/*
 * 缝合自 bunnyi116/fabric-bedrock-miner（原类：com.github.bunnyi116.bedrockminer.task.TaskLookManager）。
 * 原版通过自家 ServerboundMovePlayerPacketMixin 在移动包出站时覆写 yaw/pitch；
 * 缝合后该 mixin 与打印机的 MixinServerboundMovePlayerPacket 注入点完全相同（同点双 @ModifyVariable 会互相覆盖），
 * 故改走打印机的静默看向通道：ActionManager.look（由打印机既有 mixin 应用），引擎内不再有自己的移动包 mixin。
 */
package me.aleksilassila.litematica.printer.bedrock.task;

import me.aleksilassila.litematica.printer.bedrock.util.DirectionUtils;
import me.aleksilassila.litematica.printer.bedrock.util.NetworkUtils;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.PlayerLook;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.jetbrains.annotations.Nullable;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.player;

public class TaskLookManager {
    public static final TaskLookManager INSTANCE = new TaskLookManager();

    private boolean modify = false;
    private float yaw = 0F;
    private float pitch = 0F;
    private int ticks = 0;
    private @Nullable Task task = null;

    /** 把当前伪装角度写入打印机的静默看向通道（原 getYaw/getPitch + 自家 mixin 的等效替代） */
    private void apply() {
        ActionManager.INSTANCE.setLook(new PlayerLook(this.yaw, this.pitch));
    }

    /** 当前生效的注视方向（伪装中用伪装角度，否则用玩家真实角度） */
    public Direction getPlacementDirection() {
        float currentYaw = this.modify ? this.yaw : (player != null ? player.getYRot() : 0F);
        float currentPitch = this.modify ? this.pitch : (player != null ? player.getXRot() : 0F);
        return DirectionUtils.orderedByNearest(currentYaw, currentPitch)[0].getOpposite();
    }

    public void sendPlayerLookPacket() {
        // 缝合修正：原版传 (getXRot(), getYRot())，yaw/pitch 颠倒（上游伪装期靠自家 mixin 全量
        // 覆写出站包角度掩盖了它）。伪装期该包仍会被静默看向通道改写为伪装角度；
        // 复位后的恢复包现在带出正确的玩家真实旋转。
        sendLookPacket(player != null ? player.getYRot() : 0F, player != null ? player.getXRot() : 0F);
    }

    public void sendLookPacket(Direction facing) {
        Direction playerShouldBeFacing = facing.getOpposite();
        float lookYaw = DirectionUtils.getRequiredYaw(playerShouldBeFacing);
        float lookPitch = DirectionUtils.getRequiredPitch(playerShouldBeFacing);
        sendLookPacket(lookYaw, lookPitch);
    }

    public static void sendLookPacket(float lookYaw, float lookPitch) {
        if (!me.aleksilassila.litematica.printer.bedrock.BedrockEngine.gameVariableIsValid()) return;
        NetworkUtils.sendPacket(getLookPacket(lookYaw, lookPitch));
    }

    public static ServerboundMovePlayerPacket getLookPacket(float lookYaw, float lookPitch) {
        boolean onGround = player != null && player.onGround();
        //#if MC > 12101
        return new ServerboundMovePlayerPacket.Rot(lookYaw, lookPitch, onGround, false);
        //#else
        //$$ return new ServerboundMovePlayerPacket.Rot(lookYaw, lookPitch, onGround);
        //#endif
    }

    // ===== 缝合改动（2026-11-14 每拍包纪律）：转头一拍至多一次 =====
    /** 本拍是否已发送转头包（TaskManager.newTickDiscipline() 重置） */
    private static boolean lookSentThisTick;

    public static void newTick() {
        lookSentThisTick = false;
    }

    /**
     * 带纪律检查的转头包发送：本拍已有转头包则拒绝（返回 false），调用方据此
     * 把整个放置步延后一拍——转头包与放置包必须同拍配套，不能只发其一。
     */
    public static boolean trySendLookPacket(float lookYaw, float lookPitch) {
        if (!me.aleksilassila.litematica.printer.bedrock.BedrockEngine.gameVariableIsValid() || lookSentThisTick) {
            return false;
        }
        lookSentThisTick = true;
        sendLookPacket(lookYaw, lookPitch);
        return true;
    }

    /** 本拍转头配额是否已用（放置步入口据此延后：转头包与放置包必须同拍配套） */
    public static boolean isLookUsedThisTick() {
        return lookSentThisTick;
    }

    /** 标记本拍转头配额已用（调用方随后自行发送转头包） */
    public static void markLookSent() {
        lookSentThisTick = true;
    }

    /** 伪装置位（原 set）：转头包被本拍纪律拒绝时返回 false，调用方延后整步 */
    public boolean trySet(Direction facing, Task task) {
        Direction playerShouldBeFacing = facing.getOpposite();
        float lookYaw = DirectionUtils.getRequiredYaw(playerShouldBeFacing);
        float lookPitch = DirectionUtils.getRequiredPitch(playerShouldBeFacing);
        if (!trySendLookPacket(lookYaw, lookPitch)) {
            return false;
        }
        this.task = task;
        this.yaw = lookYaw;
        this.pitch = lookPitch;
        this.modify = true;
        this.ticks = 0;   // 缝合改动：每段转头保持都拿满 20gt 自动复位窗口（原版计数器跨段残留会提前打断）
        this.apply();
        return true;
    }

    public void reset() {
        this.modify = false;
        this.task = null;
        ActionManager.INSTANCE.setLook(null);
        // 复位恢复包尽力而为：本拍转头配额已用完就跳过（静默看向通道已清空，
        // 下一个移动包自带真实旋转，服务端角度自然校正）
        if (!lookSentThisTick) {
            this.sendPlayerLookPacket();
        }
    }

    public void tick() {
        if (this.isModify()) {   // 自动重置视角
            if (this.ticks++ > 20) {
                this.ticks = 0;
                this.reset();
            }
        }
    }

    public boolean isModify() {
        return this.modify;
    }

    public @Nullable Task getTask() {
        return this.task;
    }
}

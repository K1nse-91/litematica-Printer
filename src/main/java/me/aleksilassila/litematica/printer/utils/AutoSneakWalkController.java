package me.aleksilassila.litematica.printer.utils;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.go.GoManager;
import me.aleksilassila.litematica.printer.mixin.printer.mc.ClientInputAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

import java.util.IdentityHashMap;
import java.util.Map;

/** Client-thread input injection. Never changes KeyMapping states or the camera. */
public final class AutoSneakWalkController {
    private static final Map<ClientInput, Input> writtenInputs = new IdentityHashMap<>();
    private static ClientLevel world;
    private static LocalPlayer owner;

    private AutoSneakWalkController() {}

    /** Runs even when inventory automation or block work pauses the normal handler chain. */
    public static void tick(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || player == null || mc.level == null || !player.isAlive() || player.isSpectator()
                || (world != null && (world != mc.level || owner != player))) {
            reset();
        }
    }

    /** Configuration callbacks are guarded by ConfigLoadGuard; disabling releases input immediately. */
    public static void onToggleChanged() {
        if (!Configs.Special.AUTO_SNEAK_WALK.getBooleanValue()) {
            releaseInput();
            world = null;
            owner = null;
        }
    }

    public static void reset() {
        releaseInput();
        world = null;
        owner = null;
        if (Configs.Special.AUTO_SNEAK_WALK.getBooleanValue()) Configs.Special.AUTO_SNEAK_WALK.setBooleanValue(false);
    }

    private static void releaseInput() {
        for (var entry : writtenInputs.entrySet()) {
            ClientInput input = entry.getKey();
            // Identity is deliberate: an equal but fresh vanilla input belongs to the keyboard, not us.
            if (input.keyPresses == entry.getValue()) {
                input.keyPresses = new Input(false, false, false, false, false, false, false);
                ((ClientInputAccessor) input).printer$setMoveVector(Vec2.ZERO);
            }
        }
        writtenInputs.clear();
    }

    public static void onApplyInput(LocalPlayer player) {
        tick(player);
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || player == null || player != mc.player || mc.level == null || player.input == null) return;
        if ((mc.getCameraEntity() != null && mc.getCameraEntity() != player)
                || !Configs.Special.AUTO_SNEAK_WALK.getBooleanValue()
                || GoManager.INSTANCE.isActive()) {
            releaseInput();
            return;
        }
        if (player.isSleeping() || player.isPassenger() || player.getAbilities().flying || player.isFallFlying()) {
            releaseInput();
            return;
        }
        // Also clear swapped-out input objects (e.g. a mod's dummy input), without changing current keyboard input.
        var iterator = writtenInputs.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.getKey() != player.input) {
                if (entry.getKey().keyPresses == entry.getValue()) {
                    entry.getKey().keyPresses = new Input(false, false, false, false, false, false, false);
                    ((ClientInputAccessor) entry.getKey()).printer$setMoveVector(Vec2.ZERO);
                }
                iterator.remove();
            }
        }
        Input old = player.input.keyPresses;
        if (old == null) return;
        float strafe = old.left() == old.right() ? 0.0F : old.left() ? 1.0F : -1.0F;
        float forward = 1.0F;
        if (strafe != 0.0F) { strafe *= 0.70710677F; forward *= 0.70710677F; }
        Input injected = new Input(true, false, old.left(), old.right(), old.jump(), true, false);
        player.input.keyPresses = injected;
        ((ClientInputAccessor) player.input).printer$setMoveVector(new Vec2(strafe, forward));
        writtenInputs.put(player.input, injected);
        world = mc.level;
        owner = player;
        player.setSprinting(false);
    }
}

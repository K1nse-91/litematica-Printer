package me.aleksilassila.litematica.printer.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Keeps JSON deserialization free of UI and gameplay side effects.
 * Accessed on the client thread, like malilib config loading and callbacks.
 */
public final class ConfigLoadGuard {
    private static int loadDepth;
    private static boolean callbacksActive;
    private static final Map<Object, Runnable> pending = new LinkedHashMap<>();

    private ConfigLoadGuard() {
    }

    static void beginLoad() {
        ++loadDepth;
    }

    static void endLoad() {
        --loadDepth;
    }

    public static boolean isLoading() {
        return loadDepth != 0;
    }

    /** Called only after initial config loading and callback registration. */
    public static void activateCallbacks() {
        callbacksActive = true;
    }

    public static <T> Consumer<T> guard(Consumer<T> callback) {
        return new Consumer<>() {
            @Override
            public void accept(T config) {
                // Startup values have no previous runtime state to clean up.
                if (!callbacksActive) {
                    return;
                }
                if (isLoading()) {
                    // Coalesce repeated changes; callbacks see the final config values.
                    pending.put(this, () -> callback.accept(config));
                } else {
                    callback.accept(config);
                }
            }
        };
    }

    /** Invoked by player ticks or an already open config screen, never by load(). */
    public static void flushPendingCallbacks() {
        if (!callbacksActive || isLoading() || pending.isEmpty()) {
            return;
        }
        var callbacks = new ArrayList<>(pending.values());
        pending.clear();
        callbacks.forEach(Runnable::run);
    }
}

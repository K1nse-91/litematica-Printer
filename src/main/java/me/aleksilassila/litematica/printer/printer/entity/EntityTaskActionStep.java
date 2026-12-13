package me.aleksilassila.litematica.printer.printer.entity;

import me.aleksilassila.litematica.printer.printer.action.Action;
import org.jetbrains.annotations.Nullable;

public record EntityTaskActionStep(
        @Nullable Action action,
        @Nullable Runnable onSent,
        @Nullable Runnable onFailed
) {
    public static final EntityTaskActionStep PASS = new EntityTaskActionStep(null, null, null);
}

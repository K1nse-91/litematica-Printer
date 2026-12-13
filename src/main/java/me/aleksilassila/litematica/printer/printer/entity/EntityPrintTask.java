package me.aleksilassila.litematica.printer.printer.entity;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

public interface EntityPrintTask {
    BlockPos pos();

    boolean shouldKeep(ClientLevel level, WorldSchematic schematic);

    @Nullable
    EntityTaskActionStep buildStep(SchematicBlockContext context);
}

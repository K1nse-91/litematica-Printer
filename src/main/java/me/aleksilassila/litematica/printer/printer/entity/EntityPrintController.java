package me.aleksilassila.litematica.printer.printer.entity;

import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.handler.handlers.PrintHandler;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * 统一管理无轨矿车、展示框、盔甲架三类跨 tick 实体打印任务，接入 EMT PrintHandler。
 */
public final class EntityPrintController {
    public static final EntityPrintController INSTANCE = new EntityPrintController();

    private final Map<Long, EntityPrintTask> activeTasks = new LinkedHashMap<>();

    private EntityPrintController() {
    }

    public void reset() {
        this.activeTasks.clear();
        RaillessMinecartPrintTask.clearRuntimeState();
        ItemFramePrintTask.clearRuntimeState();
        ArmorStandPrintTask.clearRuntimeState();
    }

    public int tickAndExecute(
            PrintHandler handler,
            ClientLevel level,
            LocalPlayer player,
            PrinterBox box,
            int maxExecs,
            AtomicReference<Boolean> skipIteration
    ) {
        WorldSchematic schematic = SchematicWorldHandler.getSchematicWorld();
        if (level == null || player == null || schematic == null || box == null) {
            this.activeTasks.clear();
            return 0;
        }

        boolean anyEnabled = Configs.Print.PRINT_RAILLESS_MINECART.getBooleanValue()
                || Configs.Print.PRINT_ITEM_FRAME.getBooleanValue()
                || Configs.Print.PRINT_ARMOR_STAND.getBooleanValue();
        if (!anyEnabled && this.activeTasks.isEmpty()) {
            return 0;
        }

        Iterator<Map.Entry<Long, EntityPrintTask>> it = this.activeTasks.entrySet().iterator();
        while (it.hasNext()) {
            EntityPrintTask task = it.next().getValue();
            if (!task.shouldKeep(level, schematic) || !handler.isPositionAllowedBySelection(task.pos())) {
                it.remove();
            }
        }

        Predicate<BlockPos> filter = pos ->
                PlayerUtils.canInteracted(pos)
                        && handler.isPositionAllowedBySelection(pos)
                        && !this.activeTasks.containsKey(pos.asLong());

        if (Configs.Print.PRINT_RAILLESS_MINECART.getBooleanValue()) {
            for (BlockPos pos : RaillessMinecartPrintTask.collectCandidatePositions(level, schematic, player, box, filter)) {
                EntityPrintTask created = RaillessMinecartPrintTask.tryCreate(level, schematic, player, pos);
                if (created != null) {
                    this.activeTasks.put(pos.asLong(), created);
                }
            }
        }
        if (Configs.Print.PRINT_ITEM_FRAME.getBooleanValue()) {
            for (BlockPos pos : ItemFramePrintTask.collectCandidatePositions(level, schematic, player, box, filter)) {
                EntityPrintTask created = ItemFramePrintTask.tryCreate(level, schematic, player, pos);
                if (created != null) {
                    this.activeTasks.put(pos.asLong(), created);
                }
            }
        }
        if (Configs.Print.PRINT_ARMOR_STAND.getBooleanValue()) {
            for (BlockPos pos : ArmorStandPrintTask.collectCandidatePositions(level, schematic, player, box, filter)) {
                EntityPrintTask created = ArmorStandPrintTask.tryCreate(level, schematic, player, pos);
                if (created != null) {
                    this.activeTasks.put(pos.asLong(), created);
                }
            }
        }

        if (this.activeTasks.isEmpty()) {
            return 0;
        }

        Minecraft client = Minecraft.getInstance();
        int executed = 0;
        for (EntityPrintTask task : ArrayListCopy(this.activeTasks)) {
            if (skipIteration.get() || (maxExecs > 0 && executed >= maxExecs)) {
                break;
            }
            if (handler.isBlockCooldownActive(task.pos())) {
                continue;
            }
            SchematicBlockContext context = new SchematicBlockContext(client, level, schematic, task.pos());
            EntityTaskActionStep step = task.buildStep(context);
            if (step == null || step.action() == null) {
                continue;
            }
            if (handler.executeEntityStep(context, step, skipIteration)) {
                executed++;
            }
        }
        return executed;
    }

    private static java.util.List<EntityPrintTask> ArrayListCopy(Map<Long, EntityPrintTask> map) {
        return new java.util.ArrayList<>(map.values());
    }
}

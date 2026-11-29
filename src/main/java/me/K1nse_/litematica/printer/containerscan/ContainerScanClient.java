//#if MC >= 260100
package me.K1nse_.litematica.printer.containerscan;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.data.EntityDataManager;
import fi.dy.masa.litematica.tool.ToolMode;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.PositionUtils.Corner;
import fi.dy.masa.malilib.event.TickHandler;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.util.GuiUtils;
import me.K1nse_.litematica.printer.utils.servux.ServuxContainerSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

/**
 * 投影容器选区扫描（合并自 projection-containers，由「特殊功能 -> 容器获取模式」开关解锁）：
 * 开启开关后在 Litematica 木棍模式（Ctrl+滚轮）中出现「容器获取」模式；
 * 切到该模式后，左/右键选区并自动读取容器、绘制 3D 浮窗，按鼠标中键打开容器清单界面。
 */
public final class ContainerScanClient {
    private static final int SELECTION_SETTLE_TICKS = 3;
    private static ContainerScanClient instance;

    private final WorldContainerOverlay worldOverlay = new WorldContainerOverlay();
    private ScanSettings settings;
    private SelectionScan activeScan;
    private SelectionScan currentScan;
    private ScanKey observedSelection;
    private int settleTicks;

    private ContainerScanClient() {
    }

    public static void init() {
        if (instance != null) {
            return;
        }
        ContainerScanClient client = new ContainerScanClient();
        client.settings = ScanSettings.load();
        TickHandler.getInstance().registerClientTickHandler(client::tick);
        OverlayRenderer.register(client.worldOverlay);
        instance = client;
    }

    public static void resetRuntime() {
        if (instance != null) {
            instance.clearScan();
        }
    }

    Set<Identifier> containerTypes() {
        return settings.types();
    }

    Map<Identifier, Block> detectedContainerTypes() {
        return currentScan == null ? Map.of() : currentScan.detectedTypes();
    }

    void saveSettings(Set<Identifier> types) throws IOException {
        ScanSettings updated = new ScanSettings(types);
        updated.save();
        settings = updated;
    }

    SelectionScan startScan() {
        Minecraft client = Minecraft.getInstance();
        return startScan(client, scanKey(client));
    }

    SelectionScan scanForScreen() {
        Minecraft client = Minecraft.getInstance();
        ScanKey key = scanKey(client);
        return currentScan != null && key.equals(observedSelection) ? currentScan : startScan(client, key);
    }

    private SelectionScan startScan(Minecraft client, ScanKey key) {
        finishActiveScan();
        observedSelection = key;
        settleTicks = 0;
        currentScan = new SelectionScan(client, key.bounds(), key.types());
        activeScan = currentScan;
        worldOverlay.show(currentScan);
        return currentScan;
    }

    private ScanKey scanKey(Minecraft client) {
        var selection = DataManager.getSelectionManager().getCurrentSelection();
        return new ScanKey(client.level, SelectionScan.selectionBounds(selection), settings.types());
    }

    private void finishActiveScan() {
        activeScan = null;
        ServuxContainerSync.clearRawRequests();
    }

    private void clearScan() {
        finishActiveScan();
        currentScan = null;
        observedSelection = null;
        worldOverlay.show(null);
    }

    public static void onToggleChanged(boolean enabled) {
        if (!enabled) {
            if ("LITEMATICA_CONTAINER_SCAN".equals(DataManager.getToolMode().name())) {
                DataManager.setToolMode(ToolMode.AREA_SELECTION);
            }
            if (instance != null) {
                instance.clearScan();
            }
        }
    }

    public static boolean isFeatureEnabled() {
        return me.K1nse_.litematica.printer.config.Configs.Special.CONTAINER_SCAN.getBooleanValue();
    }

    public static boolean isContainerMode() {
        return isFeatureEnabled() && "LITEMATICA_CONTAINER_SCAN".equals(DataManager.getToolMode().name());
    }

    public static boolean handleToolClick(Corner corner) {
        if (instance == null || !isContainerMode()
                || !Configs.Visuals.ENABLE_RENDERING.getBooleanValue() || !canUseTool()) {
            return false;
        }
        if (corner == Corner.NONE) {
            instance.openScan();
        } else {
            Minecraft client = Minecraft.getInstance();
            var selections = DataManager.getSelectionManager();
            var selection = selections.getCurrentSelection();
            var box = selection == null ? null : selection.getSelectedSubRegionBox();
            if (box != null) {
                var previous = box.getPosition(corner);
                selection.setOriginSelected(false);
                selections.setPositionOfCurrentSelectionToRayTrace(client, corner, false, 200);
                if (!Objects.equals(previous, box.getPosition(corner))) {
                    instance.clearScan();
                }
            }
        }
        return true;
    }

    private static boolean canUseTool() {
        Minecraft client = Minecraft.getInstance();
        return client.level != null && client.player != null && GuiUtils.getCurrentScreen() == null
                && Configs.Generic.TOOL_ITEM_ENABLED.getBooleanValue() && EntityUtils.hasToolItem(client.player);
    }

    private void openScan() {
        GuiBase.openGui(new ScanScreen(this));
    }

    private void tick(Minecraft client) {
        if (!isFeatureEnabled() && "LITEMATICA_CONTAINER_SCAN".equals(DataManager.getToolMode().name())) {
            DataManager.setToolMode(ToolMode.AREA_SELECTION);
        }
        if (client.level == null || client.player == null || !isContainerMode()
                || !Configs.Generic.TOOL_ITEM_ENABLED.getBooleanValue()
                || !Configs.Visuals.ENABLE_RENDERING.getBooleanValue()) {
            if (observedSelection != null || currentScan != null) {
                clearScan();
            }
            return;
        }
        ScanKey key = scanKey(client);
        if (!key.equals(observedSelection)) {
            clearScan();
            observedSelection = key;
            settleTicks = SELECTION_SETTLE_TICKS;
        }
        if (currentScan == null && --settleTicks <= 0) {
            startScan(client, key);
        }
        if (activeScan != null) {
            activeScan.tick(client, EntityDataManager.getInstance());
            if (activeScan.isFinished()) {
                finishActiveScan();
            }
        }
    }

    static Component text(String key, Object... args) {
        return Component.translatable("container_scan." + key, args);
    }

    private record ScanKey(ClientLevel level, List<SelectionScan.Bounds> bounds, Set<Identifier> types) {
    }
}
//#endif

package me.aleksilassila.litematica.printer.utils;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.selection.SelectionMode;
//#if MC >= 260200
//$$ import fi.dy.masa.litematica.util.EasyPlaceUtils;
//#else
import fi.dy.masa.litematica.util.WorldUtils;
//#endif
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.printer.SchematicStateCache;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

//#if MC < 11900
//$$ import fi.dy.masa.malilib.util.SubChunkPos;
//#endif

@SuppressWarnings({"BooleanMethodIsAlwaysInverted", "BooleanMethodIsAlwaysInverted"})
@Environment(EnvType.CLIENT)
public class LitematicaUtils {
    public static final Minecraft client = Minecraft.getInstance();
    public static final LitematicaUtils INSTANCE = new LitematicaUtils();

    private LitematicaUtils() {
    }

    public static boolean isPositionWithinRange(BlockPos pos) {
        return DataManager.getRenderLayerRange().isPositionWithinRange(pos);
    }

    /**
     * 使用servux协议的精准放置命中点：把原理图目标状态的属性编码进命中向量
     * x 的整数偏移（Servux 精准放置协议 V3），由服务器上的 Servux 解码还原，
     * 保证朝向/延迟等属性与投影一致。
     *
     * <p>协议恒为 V3，不查询 litematica 侧的 easyPlaceProtocolVersion 配置。
     */
    public static Vec3 useServuxProtocolPlacement(BlockPos pos, BlockState stateSchematic) {
        if (Configs.Place.USE_SERVUX_PROTOCOL.getBooleanValue()) {
            Vec3 hitPos = Vec3.atLowerCornerOf(pos);
            //#if MC >= 260200
            //$$ return EasyPlaceUtils.applyPlacementProtocolV3(pos, stateSchematic, hitPos);
            //#else
            return WorldUtils.applyPlacementProtocolV3(pos, stateSchematic, hitPos);
            //#endif
        }
        return null;
    }
    /**
     * 判断位置是否位于当前加载的投影范围内。
     *
     * <p>与 Litematica 原版默认范围不同，这里按「原理图子区域内容盒」判定
     * （即原理图实际包含方块的范围），而不是完整的放置盒。放置盒会覆盖大量
     * 空气/空白区域，若按放置盒判定，"多余方块"会把投影盒覆盖的地形也破坏。
     *
     * @param pos 要检测的方块位置
     * @return 如果位置属于图纸结构的一部分，则返回 true，否则返回 false
     */
    public static boolean isSchematicBlock(BlockPos pos) {
        return getSchematicBlockState(pos) != null;
    }

    /**
     * Reads the target state directly from schematic data, independent of render chunks.
     *
     * <p>实际查询与缓存由 {@link SchematicStateCache} 提供：subregion 盒索引与放置变换
     * 预计算 + 按位置缓存，原理图变化（placement 指纹 / 保底 TTL）时自动失效。
     */
    public static BlockState getSchematicBlockState(BlockPos pos) {
        if (pos == null) {
            return null;
        }
        return SchematicStateCache.INSTANCE.getSchematicState(pos);
    }

    public static boolean isWithinSelection1ModeRange(BlockPos pos) {
        AreaSelection selection = DataManager.getSelectionManager().getCurrentSelection();
        if (selection == null) return false;
        if (DataManager.getSelectionManager().getSelectionMode() == SelectionMode.NORMAL) {
            List<Box> arr = selection.getAllSubRegionBoxes();
            for (Box box : arr) {
                if (comparePos(box, pos)) {
                    return true;
                }
            }
            return false;
        } else {
            Box box = selection.getSubRegionBox(DataManager.getSimpleArea().getName());
            return comparePos(box, pos);
        }
    }

    /**
     * 排流体选区判定：选区内必过；开启「选区接触方块计入范围」后，
     * 不在选区内但与选区方块接触（按曼哈顿距离，到选区盒距离为 1，即面相邻的六个方向）的方块也算入范围。
     */
    public static boolean isWithinSelection1ModeRangeOrTouching(BlockPos pos) {
        AreaSelection selection = DataManager.getSelectionManager().getCurrentSelection();
        if (selection == null) return false;
        boolean touching = Configs.Fluid.FLUID_INCLUDE_TOUCHING.getBooleanValue();
        if (DataManager.getSelectionManager().getSelectionMode() == SelectionMode.NORMAL) {
            List<Box> arr = selection.getAllSubRegionBoxes();
            for (Box box : arr) {
                if (comparePos(box, pos)) {
                    return true;
                }
                if (touching && touchesSelectionBox(box, pos)) {
                    return true;
                }
            }
            return false;
        } else {
            Box box = selection.getSubRegionBox(DataManager.getSimpleArea().getName());
            return comparePos(box, pos) || (touching && touchesSelectionBox(box, pos));
        }
    }

    /**
     * pos 与选区盒是否接触：按曼哈顿距离计算，pos 到选区盒的距离为 1（面相邻的六个方向），棱/角相邻不算
     */
    private static boolean touchesSelectionBox(Box box, BlockPos pos) {
        if (box == null || box.getPos1() == null || box.getPos2() == null || pos == null) return false;
        int minX = Math.min(box.getPos1().getX(), box.getPos2().getX());
        int maxX = Math.max(box.getPos1().getX(), box.getPos2().getX());
        int minY = Math.min(box.getPos1().getY(), box.getPos2().getY());
        int maxY = Math.max(box.getPos1().getY(), box.getPos2().getY());
        int minZ = Math.min(box.getPos1().getZ(), box.getPos2().getZ());
        int maxZ = Math.max(box.getPos1().getZ(), box.getPos2().getZ());
        int dx = Math.max(Math.max(minX - pos.getX(), pos.getX() - maxX), 0);
        int dy = Math.max(Math.max(minY - pos.getY(), pos.getY() - maxY), 0);
        int dz = Math.max(Math.max(minZ - pos.getZ(), pos.getZ() - maxZ), 0);
        return dx + dy + dz == 1;
    }

    static boolean comparePos(Box box, BlockPos pos) {
        if (box == null || box.getPos1() == null || box.getPos2() == null || pos == null) return false;
        PrinterBox printerBox = new PrinterBox(box.getPos1(), box.getPos2());
        return printerBox.contains(pos);
    }

    /** 获取当前 Litematica 选区（两点框）对应的 PrinterBox 列表，供自动挖沟使用 */
    public static List<PrinterBox> createSelection1Boxes() {
        AreaSelection selection = DataManager.getSelectionManager().getCurrentSelection();
        if (selection == null) {
            return List.of();
        }
        List<PrinterBox> result = new ArrayList<>();
        if (DataManager.getSelectionManager().getSelectionMode() == SelectionMode.NORMAL) {
            for (Box box : selection.getAllSubRegionBoxes()) {
                if (box != null && box.getPos1() != null && box.getPos2() != null) {
                    result.add(new PrinterBox(box.getPos1(), box.getPos2()));
                }
            }
        } else {
            Box box = selection.getSubRegionBox(DataManager.getSimpleArea().getName());
            if (box != null && box.getPos1() != null && box.getPos2() != null) {
                result.add(new PrinterBox(box.getPos1(), box.getPos2()));
            }
        }
        return result;
    }

    /** Union membership: a cell inside any subregion is never an external wall cell. */
    public static boolean isWithinSelectionBoxes(List<PrinterBox> boxes, BlockPos pos) {
        return pos != null && boxes.stream().anyMatch(box -> box.contains(pos));
    }

    /** Face contact with the real selection union, including the roof; never interaction-box edges. */
    public static boolean isOutsideSelectionTouching(List<PrinterBox> boxes, BlockPos pos) {
        return isOutsideSelectionTouching(boxes, pos, false);
    }

    /** FILL can include the bottom face too, matching FLUID_INCLUDE_TOUCHING's existing six-face rule. */
    public static boolean isOutsideSelectionTouching(List<PrinterBox> boxes, BlockPos pos, boolean includeBelow) {
        if (pos == null || isWithinSelectionBoxes(boxes, pos)) return false;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
            if (!includeBelow && side == net.minecraft.core.Direction.DOWN) continue;
            if (isWithinSelectionBoxes(boxes, pos.relative(side.getOpposite()))) return true;
        }
        return false;
    }

}
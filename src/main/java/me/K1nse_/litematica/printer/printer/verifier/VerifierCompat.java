package me.K1nse_.litematica.printer.printer.verifier;

import java.lang.reflect.Method;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.BlockMismatch;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.MismatchRenderPos;
import fi.dy.masa.litematica.schematic.verifier.SchematicVerifier.MismatchType;
//#if MC >= 260100
import fi.dy.masa.malilib.util.position.IntBoundingBox;
//#else
//$$ import fi.dy.masa.malilib.util.IntBoundingBox;
//#endif
import net.minecraft.world.level.block.state.BlockState;

/**
 * BlockMismatch 字段/访问器兼容层：
 * litematica 0.27.x（MC 26.1）用公开字段，0.28+（MC 26.2/26.3）改为 record 访问器。
 */
public final class VerifierCompat {
    private VerifierCompat() {
    }

    public static MismatchType type(BlockMismatch mismatch) {
        //#if MC >= 260200
        //$$ return mismatch.mismatchType();
        //#else
        return mismatch.mismatchType;
        //#endif
    }

    public static BlockState expected(BlockMismatch mismatch) {
        //#if MC >= 260200
        //$$ return mismatch.stateExpected();
        //#else
        return mismatch.stateExpected;
        //#endif
    }

    public static BlockState found(BlockMismatch mismatch) {
        //#if MC >= 260200
        //$$ return mismatch.stateFound();
        //#else
        return mismatch.stateFound;
        //#endif
    }
    // ---- IntBoundingBox：malilib 0.27.x(1.21.11) 与 0.29+ 为 record 的 minX()，0.28(26.1) 用 getMinX() ----

    public static int minX(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.minX();
        //#else
        return box.getMinX();
        //#endif
    }

    public static int minY(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.minY();
        //#else
        return box.getMinY();
        //#endif
    }

    public static int minZ(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.minZ();
        //#else
        return box.getMinZ();
        //#endif
    }

    public static int maxX(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.maxX();
        //#else
        return box.getMaxX();
        //#endif
    }

    public static int maxY(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.maxY();
        //#else
        return box.getMaxY();
        //#endif
    }

    public static int maxZ(IntBoundingBox box) {
        //#if MC >= 260200 || MC < 260100
        //$$ return box.maxZ();
        //#else
        return box.getMaxZ();
        //#endif
    }
    // ---- MismatchRenderPos：0.27 字段 / 0.28+ record 访问器 ----

    public static MismatchType renderType(MismatchRenderPos pos) {
        //#if MC >= 260200
        //$$ return pos.type();
        //#else
        return pos.type;
        //#endif
    }

    public static net.minecraft.core.BlockPos renderPos(MismatchRenderPos pos) {
        //#if MC >= 260200
        //$$ return pos.pos();
        //#else
        return pos.pos;
        //#endif
    }

    private static volatile Method layerRangeGetAxisMethod;
    private static volatile boolean layerRangeGetAxisChecked;

    /**
     * 兼容各版本 MaLiLib 的 LayerRange.getAxis() 返回类型差异：
     * 0.28/0.29.0 返回 malilib.util.position.Direction$Axis，而 0.28.12/0.29.6/0.30+ 返回 MC 原版 Direction$Axis，
     * 直接编译期调用会把返回类型写死进字节码描述符，运行时遇到其他小版本就会触发 NoSuchMethodError。
     */
    public static int layerAxisOrdinal(Object layerRange) {
        if (layerRange == null) {
            return 1;
        }
        try {
            Method method = layerRangeGetAxisMethod;
            if (!layerRangeGetAxisChecked) {
                method = layerRange.getClass().getMethod("getAxis");
                method.setAccessible(true);
                layerRangeGetAxisMethod = method;
                layerRangeGetAxisChecked = true;
            }
            if (method != null) {
                Object axis = method.invoke(layerRange);
                if (axis instanceof Enum<?> enumValue) {
                    return enumValue.ordinal();
                }
            }
        } catch (Throwable ignored) {
        }
        return 1;
    }
}
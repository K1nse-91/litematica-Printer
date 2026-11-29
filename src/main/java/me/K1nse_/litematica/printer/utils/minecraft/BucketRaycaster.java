package me.K1nse_.litematica.printer.utils.minecraft;

import me.K1nse_.litematica.printer.printer.PlayerLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 为 {@link net.minecraft.world.item.BucketItem} 查找满足原版 {@code getPlayerPOVHitResult} 射线校验的视角。
 */
public final class BucketRaycaster {
    private static final Direction[] SUPPORT_ORDER = {
            Direction.DOWN,
            Direction.NORTH,
            Direction.SOUTH,
            Direction.EAST,
            Direction.WEST,
            Direction.UP
    };
    private static final double[][] FACE_UV_OFFSETS = {
            {0.0D, 0.0D},
            {-0.26D, 0.0D},
            {0.26D, 0.0D},
            {0.0D, -0.26D},
            {0.0D, 0.26D}
    };

    private BucketRaycaster() {
    }

    public record HitLook(PlayerLook look, Direction side) {
    }

    /** 查找直接命中可含水方块 {@code targetPos} 的视角（供水桶对干燥含水方块注水）。 */
    @Nullable
    public static HitLook findWaterlogHit(ClientLevel level, LocalPlayer player, BlockPos targetPos) {
        BlockState state = level.getBlockState(targetPos);
        VoxelShape shape = state.getShape(level, targetPos);
        if (shape.isEmpty()) {
            return null;
        }
        AABB worldBox = shape.bounds().move(targetPos);
        Vec3 boxCenter = worldBox.getCenter();
        Vec3 eyePos = player.getEyePosition();
        double reach = getReach(player);

        for (Direction face : Direction.values()) {
            Vec3 faceCenter = faceCenter(worldBox, face);
            Vec3 normal = Vec3.atLowerCornerOf(DirectionUtils.getVector(face));
            if (eyePos.subtract(faceCenter).dot(normal) <= 1.0E-4D) {
                continue;
            }
            for (double[] uv : FACE_UV_OFFSETS) {
                Vec3 sample = facePoint(worldBox, face, uv[0], uv[1]).lerp(boxCenter, 0.03D);
                PlayerLook look = lookAt(eyePos, sample);
                BlockHitResult hit = raycastBlock(level, player, eyePos, look, reach);
                if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(targetPos)) {
                    return new HitLook(look, face);
                }
            }
        }
        return null;
    }

    /** 查找将流体倒入 {@code fluidPos} 时，能够命中其有效实心支撑面的视角。 */
    @Nullable
    public static HitLook findFluidSourceHit(ClientLevel level, LocalPlayer player, BlockPos fluidPos, Fluid fluid) {
        Vec3 eyePos = player.getEyePosition();
        double reach = getReach(player);

        for (Direction supportDir : SUPPORT_ORDER) {
            BlockPos supportPos = fluidPos.relative(supportDir);
            BlockState supportState = level.getBlockState(supportPos);
            if (supportState.isAir() || !supportState.getFluidState().isEmpty()) {
                continue;
            }
            // BucketItem.use 若命中可接收该流体的 LiquidBlockContainer，会把液体直接注入支撑块而不会倒进 fluidPos
            if (supportState.getBlock() instanceof LiquidBlockContainer container
                    && container.canPlaceLiquid(player, level, supportPos, supportState, fluid)) {
                continue;
            }
            VoxelShape shape = supportState.getShape(level, supportPos);
            if (shape.isEmpty()) {
                continue;
            }
            Direction hitFace = supportDir.getOpposite();
            AABB worldBox = shape.bounds().move(supportPos);
            Vec3 boxCenter = worldBox.getCenter();
            Vec3 faceCenter = faceCenter(worldBox, hitFace);
            Vec3 normal = Vec3.atLowerCornerOf(DirectionUtils.getVector(hitFace));
            if (eyePos.subtract(faceCenter).dot(normal) <= 1.0E-4D) {
                continue;
            }
            for (double[] uv : FACE_UV_OFFSETS) {
                Vec3 sample = facePoint(worldBox, hitFace, uv[0], uv[1]).lerp(boxCenter, 0.02D);
                PlayerLook look = lookAt(eyePos, sample);
                BlockHitResult hit = raycastBlock(level, player, eyePos, look, reach);
                if (hit.getType() == HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(supportPos)
                        && hit.getDirection() == hitFace) {
                    return new HitLook(look, hitFace);
                }
            }
        }
        return null;
    }

    private static BlockHitResult raycastBlock(ClientLevel level, LocalPlayer player, Vec3 eyePos, PlayerLook look, double reach) {
        Vec3 view = player.calculateViewVector(look.getPitch(), look.getYaw());
        Vec3 end = eyePos.add(view.scale(reach));
        return level.clip(new ClipContext(eyePos, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private static PlayerLook lookAt(Vec3 eyePos, Vec3 target) {
        double dx = target.x - eyePos.x;
        double dy = target.y - eyePos.y;
        double dz = target.z - eyePos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float pitch = (float) Mth.wrapDegrees(-(Mth.atan2(dy, horiz) * (180.0D / Math.PI)));
        float yaw = (float) Mth.wrapDegrees(Mth.atan2(dz, dx) * (180.0D / Math.PI) - 90.0D);
        return new PlayerLook(yaw, pitch);
    }

    private static double getReach(LocalPlayer player) {
        //#if MC >= 12006
        return player.blockInteractionRange();
        //#else
        //$$ return 4.5D;
        //#endif
    }

    private static Vec3 faceCenter(AABB box, Direction face) {
        return facePoint(box, face, 0.0D, 0.0D);
    }

    private static Vec3 facePoint(AABB box, Direction face, double u, double v) {
        double cx = (box.minX + box.maxX) * 0.5D;
        double cy = (box.minY + box.maxY) * 0.5D;
        double cz = (box.minZ + box.maxZ) * 0.5D;
        double sx = box.maxX - box.minX;
        double sy = box.maxY - box.minY;
        double sz = box.maxZ - box.minZ;
        return switch (face) {
            case DOWN -> new Vec3(cx + u * sx, box.minY, cz + v * sz);
            case UP -> new Vec3(cx + u * sx, box.maxY, cz + v * sz);
            case NORTH -> new Vec3(cx + u * sx, cy + v * sy, box.minZ);
            case SOUTH -> new Vec3(cx + u * sx, cy + v * sy, box.maxZ);
            case WEST -> new Vec3(box.minX, cy + v * sy, cz + u * sz);
            case EAST -> new Vec3(box.maxX, cy + v * sy, cz + u * sz);
        };
    }
}

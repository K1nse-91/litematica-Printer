package me.aleksilassila.litematica.printer.utils;

import me.aleksilassila.litematica.printer.printer.PlayerLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BucketRaycaster {
    private static final Direction[] SUPPORT_ORDER = new Direction[]{
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
    };
    private static final double[][] FACE_UV_OFFSETS = new double[][]{
            {0.0, 0.0}, {-0.26, 0.0}, {0.26, 0.0}, {0.0, -0.26}, {0.0, 0.26}
    };

    private static final int MAX_RAYS_PER_TICK = 96;
    private static final Map<Long, Long> RETRY_AFTER = new HashMap<>();
    private static ClientLevel budgetLevel;
    private static long budgetTick = Long.MIN_VALUE;
    private static int rays;

    private BucketRaycaster() {
    }

    private static boolean begin(ClientLevel level, BlockPos pos) {
        if (budgetLevel != level) {
            budgetLevel = level;
            RETRY_AFTER.clear();
            budgetTick = Long.MIN_VALUE;
        }
        long tick = level.getGameTime();
        if (budgetTick != tick) {
            budgetTick = tick;
            rays = 0;
            if (RETRY_AFTER.size() > 4096) {
                RETRY_AFTER.clear();
            }
        }
        return rays < MAX_RAYS_PER_TICK && tick >= RETRY_AFTER.getOrDefault(pos.asLong(), Long.MIN_VALUE);
    }

    private static HitLook found(BlockPos pos, PlayerLook look, Direction side) {
        RETRY_AFTER.remove(pos.asLong());
        return new HitLook(look, side);
    }

    private static HitLook miss(ClientLevel level, BlockPos pos) {
        // 本 tick 预算用完时下一 tick 重试，几何遮挡时冷却 3 tick。
        RETRY_AFTER.put(pos.asLong(), level.getGameTime() + 3);
        return null;
    }

    @Nullable
    public static HitLook findWaterlogHit(ClientLevel level, LocalPlayer player, BlockPos targetPos) {
        if (!begin(level, targetPos)) {
            return null;
        }
        BlockState state = level.getBlockState(targetPos);
        VoxelShape shape = state.getShape(level, targetPos);
        Vec3 eyePos = player.getEyePosition();
        double reach = player.blockInteractionRange();
        int queryStart = rays;
        if (eyePos.distanceToSqr(Vec3.atCenterOf(targetPos)) > (reach + 1) * (reach + 1)) {
            return miss(level, targetPos);
        }
        List<AABB> boxes = shape.toAabbs();
        int offset = boxes.isEmpty() ? 0 : (int) Math.floorMod(level.getGameTime() / 3, boxes.size());
        for (int boxIndex = 0; boxIndex < boxes.size(); boxIndex++) {
            AABB localBox = boxes.get((boxIndex + offset) % boxes.size());
            AABB worldBox = localBox.move(targetPos);
            Vec3 boxCenter = worldBox.getCenter();
            for (Direction face : Direction.values()) {
                Vec3 normal = Vec3.atLowerCornerOf(BlockUtils.getVector(face));
                if (eyePos.subtract(faceCenter(worldBox, face)).dot(normal) <= 1.0E-4) {
                    continue;
                }
                for (double[] uv : FACE_UV_OFFSETS) {
                    if (rays >= MAX_RAYS_PER_TICK || rays - queryStart >= 48) {
                        return miss(level, targetPos);
                    }
                    PlayerLook look = lookAt(eyePos, facePoint(worldBox, face, uv[0], uv[1]).lerp(boxCenter, 0.03));
                    BlockHitResult hit = raycastBlock(level, player, eyePos, look, reach);
                    if (hit.getType() == Type.BLOCK && hit.getBlockPos().equals(targetPos)) {
                        return found(targetPos, look, hit.getDirection());
                    }
                }
            }
        }
        return miss(level, targetPos);
    }

    @Nullable
    public static HitLook findFluidSourceHit(ClientLevel level, LocalPlayer player, BlockPos fluidPos, Fluid fluid) {
        if (!begin(level, fluidPos)) {
            return null;
        }
        Vec3 eyePos = player.getEyePosition();
        double reach = player.blockInteractionRange();
        int queryStart = rays;

        for (Direction supportDir : SUPPORT_ORDER) {
            BlockPos supportPos = fluidPos.relative(supportDir);
            BlockState supportState = level.getBlockState(supportPos);
            if (!supportState.isAir()
                    && supportState.getFluidState().isEmpty()
                    && !(supportState.getBlock() instanceof LiquidBlockContainer container
                            && container.canPlaceLiquid(player, level, supportPos, supportState, fluid))) {
                VoxelShape shape = supportState.getShape(level, supportPos);
                if (!shape.isEmpty()) {
                    Direction hitFace = supportDir.getOpposite();
                    AABB worldBox = shape.bounds().move(supportPos);
                    Vec3 boxCenter = worldBox.getCenter();
                    Vec3 faceCenter = faceCenter(worldBox, hitFace);
                    Vec3 normal = Vec3.atLowerCornerOf(BlockUtils.getVector(hitFace));
                    if (!(eyePos.subtract(faceCenter).dot(normal) <= 1.0E-4)) {
                        for (double[] uv : FACE_UV_OFFSETS) {
                            if (rays >= MAX_RAYS_PER_TICK || rays - queryStart >= 48) {
                                return miss(level, fluidPos);
                            }
                            Vec3 sample = facePoint(worldBox, hitFace, uv[0], uv[1]).lerp(boxCenter, 0.02);
                            PlayerLook look = lookAt(eyePos, sample);
                            BlockHitResult hit = raycastBlock(level, player, eyePos, look, reach);
                            if (hit.getType() == Type.BLOCK
                                    && hit.getBlockPos().equals(supportPos)
                                    && hit.getDirection() == hitFace) {
                                return found(fluidPos, look, hitFace);
                            }
                        }
                    }
                }
            }
        }
        return miss(level, fluidPos);
    }

    /** Revalidate the queued view using the same outline/fluid mode as a full bucket. */
    public static boolean canPourAt(ClientLevel level, LocalPlayer player, BlockPos target, Fluid fluid, PlayerLook look) {
        BlockHitResult hit = raycastBlock(level, player, player.getEyePosition(), look, player.blockInteractionRange());
        if (hit.getType() != Type.BLOCK) return false;
        BlockState clicked = level.getBlockState(hit.getBlockPos());
        boolean accepts = clicked.getBlock() instanceof LiquidBlockContainer container
                && container.canPlaceLiquid(player, level, hit.getBlockPos(), clicked, fluid);
        return (accepts ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection())).equals(target);
    }

    private static BlockHitResult raycastBlock(ClientLevel level, LocalPlayer player, Vec3 eyePos, PlayerLook look, double reach) {
        rays++;
        Vec3 view = player.calculateViewVector(look.pitch(), look.yaw());
        Vec3 end = eyePos.add(view.scale(reach));
        return level.clip(new ClipContext(eyePos, end, Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private static PlayerLook lookAt(Vec3 eyePos, Vec3 target) {
        double dx = target.x - eyePos.x;
        double dy = target.y - eyePos.y;
        double dz = target.z - eyePos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float pitch = (float) Mth.wrapDegrees(-(Mth.atan2(dy, horiz) * (180.0 / Math.PI)));
        float yaw = (float) Mth.wrapDegrees(Mth.atan2(dz, dx) * (180.0 / Math.PI) - 90.0);
        return new PlayerLook(yaw, pitch);
    }

    private static Vec3 faceCenter(AABB box, Direction face) {
        return facePoint(box, face, 0.0, 0.0);
    }

    private static Vec3 facePoint(AABB box, Direction face, double u, double v) {
        double cx = (box.minX + box.maxX) * 0.5;
        double cy = (box.minY + box.maxY) * 0.5;
        double cz = (box.minZ + box.maxZ) * 0.5;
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

    public record HitLook(PlayerLook look, Direction side) {
    }
}

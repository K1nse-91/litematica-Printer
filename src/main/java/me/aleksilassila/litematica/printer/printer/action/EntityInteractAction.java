package me.aleksilassila.litematica.printer.printer.action;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * 面向实体（如展示框填充/旋转、盔甲架穿戴装备）的右键交互动作。
 */
public class EntityInteractAction extends Action {
    private final Entity targetEntity;
    private final boolean requiresItemSwitch;

    public EntityInteractAction(Entity targetEntity, @Nullable Item requiredItem) {
        this.targetEntity = targetEntity;
        this.requiresItemSwitch = requiredItem != null;
        if (requiredItem != null) {
            this.setItem(requiredItem);
        }
    }

    public Entity getTargetEntity() {
        return this.targetEntity;
    }

    public boolean requiresItemSwitch() {
        return this.requiresItemSwitch;
    }

    @Override
    public @Nullable Item[] getRequiredItems(Block backup) {
        return this.clickItems == null ? new Item[0] : this.clickItems;
    }

    @Override
    public @Nullable Direction getValidSide(ClientLevel world, BlockPos pos) {
        return Direction.UP;
    }
}

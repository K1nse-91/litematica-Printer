package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.core.registries.BuiltInRegistries;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/** Compact block cell with shared bounds, clipped names and inventory counts. */
public class BlockIconButton extends ButtonBase {
    private final Block block;
    private final String displayName;
    private final int availableCount;
    private final UiLayout.Box bounds;
    private boolean selected;

    public BlockIconButton(Block block, int availableCount, int x, int y, int width, int height, boolean selected) {
        super(x, y, width, height);
        this.block = block;
        this.availableCount = availableCount;
        this.bounds = new UiLayout.Box(x,y,width,height);
        this.selected = selected;
        this.displayName = block.getName().getString();
        List<String> hover = new ArrayList<>();
        hover.add(this.displayName);
        hover.add(MessageUtils.translatable("litematica_printer.gui.blocks.available", availableCount).getString());
        hover.add(BuiltInRegistries.BLOCK.getKey(block).toString());
        this.setHoverStrings(hover);
    }

    static Item previewItem(Block block) {
        if (block == Blocks.WATER) return Items.WATER_BUCKET;
        if (block == Blocks.LAVA) return Items.LAVA_BUCKET;
        if (block == Blocks.POWDER_SNOW) return Items.POWDER_SNOW_BUCKET;
        return block.asItem();
    }

    public Block getBlock() {
        return this.block;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    @Override
    public void render(GuiContext ctx, int mouseX, int mouseY, boolean hovered) {
        UiLayout.Box b = bounds.inset(1);
        hovered=bounds.contains(mouseX,mouseY);
        if (selected || hovered) Glass.rect(ctx,b.x(),b.y(),b.w(),b.h(),4,selected?Glass.SELECTED:0x203E484E);
        if (selected) Glass.ring(ctx,b.x(),b.y(),b.w(),b.h(),4,Glass.ACCENT);
        if (b.h() >= 28 && b.w() >= 20) {
            ItemStack stack = previewItem(this.block).getDefaultInstance();
            ctx.renderItem(stack,b.x()+(availableCount>0?6:(b.w()-16)/2),b.y()+3);
            if (availableCount>0) {
                String count=availableCount>99?"99+":String.valueOf(availableCount);
                int countWidth=ctx.fontRenderer().width(count);
                Glass.label(ctx,count,new UiLayout.Box(b.right()-countWidth-2,b.y()+3,countWidth,10),Glass.MUTED,false);
            }
        }
        Glass.label(ctx,this.displayName,new UiLayout.Box(b.x()+2,b.bottom()-12,Math.max(0,b.w()-4),11),Glass.TEXT,true);
    }
}

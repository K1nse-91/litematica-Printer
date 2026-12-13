package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** 与方块格同等紧凑布局的通用物品选择格（支持方块与非方块物品）。 */
public class ItemIconButton extends ButtonBase {
    private final Item item;
    private final String displayName;
    private final int availableCount;
    private final UiLayout.Box bounds;
    private boolean selected;

    public ItemIconButton(Item item, int availableCount, int x, int y, int width, int height, boolean selected) {
        super(x, y, width, height);
        this.item = item;
        this.availableCount = availableCount;
        this.bounds = new UiLayout.Box(x, y, width, height);
        this.selected = selected;
        this.displayName = item.getDefaultInstance().getHoverName().getString();
        List<String> hover = new ArrayList<>();
        hover.add(this.displayName);
        hover.add(MessageUtils.translatable("litematica_printer.gui.blocks.available", availableCount).getString());
        hover.add(BuiltInRegistries.ITEM.getKey(item).toString());
        this.setHoverStrings(hover);
    }

    public Item getItem() {
        return this.item;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    @Override
    public void render(GuiContext ctx, int mouseX, int mouseY, boolean hovered) {
        UiLayout.Box b = this.bounds.inset(1);
        hovered = this.bounds.contains(mouseX, mouseY);
        if (this.selected || hovered) {
            Glass.rect(ctx, b.x(), b.y(), b.w(), b.h(), 4, this.selected ? Glass.SELECTED : 0x203E484E);
        }
        if (this.selected) {
            Glass.ring(ctx, b.x(), b.y(), b.w(), b.h(), 4, Glass.ACCENT);
        }
        if (b.h() >= 28 && b.w() >= 20) {
            ItemStack stack = this.item.getDefaultInstance();
            ctx.renderItem(stack, b.x() + (this.availableCount > 0 ? 6 : (b.w() - 16) / 2), b.y() + 3);
            if (this.availableCount > 0) {
                String count = this.availableCount > 99 ? "99+" : String.valueOf(this.availableCount);
                int countWidth = ctx.fontRenderer().width(count);
                Glass.label(ctx, count, new UiLayout.Box(b.right() - countWidth - 2, b.y() + 3, countWidth, 10), Glass.MUTED, false);
            }
        }
        Glass.label(ctx, this.displayName, new UiLayout.Box(b.x() + 2, b.bottom() - 12, Math.max(0, b.w() - 4), 11), Glass.TEXT, true);
    }
}

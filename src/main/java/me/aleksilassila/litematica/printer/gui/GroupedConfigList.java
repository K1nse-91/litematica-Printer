package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.GuiConfigsBase;
import fi.dy.masa.malilib.gui.GuiConfigsBase.ConfigOptionWrapper;
import fi.dy.masa.malilib.gui.widgets.WidgetConfigOption;
import fi.dy.masa.malilib.gui.widgets.WidgetListConfigOptions;
import fi.dy.masa.malilib.render.GuiContext;
import java.util.ArrayList;
import java.util.Collection;

/** Inserts display-only headers after malilib's own text/keybind search has finished. */
final class GroupedConfigList extends WidgetListConfigOptions {
    private static final class Header extends ConfigOptionWrapper {
        final ConfigSections.Section section;
        Header(ConfigSections.Section section) {super("");this.section=section;}
    }
    GroupedConfigList(int x,int y,int width,int height,int configWidth,boolean keybindSearch,ConfigUi parent) {
        super(x,y,width,height,configWidth,0.0F,keybindSearch,parent);
    }
    @Override protected boolean getShouldSortList() {return false;}
    @Override protected void addNonFilteredContents(Collection<ConfigOptionWrapper> entries) {
        super.addNonFilteredContents(entries);addGroups();
    }
    @Override protected void addFilteredContents(Collection<ConfigOptionWrapper> entries) {
        super.addFilteredContents(entries);addGroups();
    }
    private void addGroups() {
        var groups=ConfigSections.map(ConfigUi.currentPage());
        var visible=new ArrayList<>(listContents);listContents.clear();
        ConfigSections.Section last=null;
        for(var wrapper:visible) {
            if(wrapper instanceof Header) continue;
            var group=groups.get(wrapper.getConfig());
            if(group!=null&&!group.equals(last)) {listContents.add(new Header(group));last=group;}
            listContents.add(wrapper);
        }
    }
    @Override
    protected WidgetConfigOption createListEntryWidget(int x,int y,int index,boolean selected,ConfigOptionWrapper wrapper) {
        if(wrapper instanceof Header header) return new HeaderWidget(x,y,browserEntryWidth,browserEntryHeight,header,index,this);
        return super.createListEntryWidget(x,y,index,selected,wrapper);
    }
    private final class HeaderWidget extends WidgetConfigOption {
        private final Header header;
        HeaderWidget(int x,int y,int width,int height,Header header,int index,GroupedConfigList owner) {
            super(x,y,width,height,0,0,header,index,GroupedConfigList.this.parent,owner);this.header=header;
        }
        @Override protected void addConfigComment(int x,int y,int width,int height,String label) {}
        @Override public boolean wasConfigModified() {return false;}
        @Override public void applyNewValueToConfig() {}
        @Override public void render(GuiContext ctx,int mouseX,int mouseY,boolean hovered) {
            String title=Glass.fit(ctx,header.section.title(),Math.max(0,width-8));
            ctx.drawString(ctx.fontRenderer(),title,x+4,y+2,Glass.ACCENT,false);
            int line=x+ctx.fontRenderer().width(title)+12;
            if(line<x+width-4) ctx.fill(line,y+6,x+width-4,y+7,Glass.EDGE);
            ctx.drawString(ctx.fontRenderer(),Glass.fit(ctx,header.section.note(),Math.max(0,width-8)),x+4,y+12,Glass.MUTED,false);
        }
        @Override public void postRenderHovered(GuiContext ctx,int mouseX,int mouseY,boolean selected) {
            if(new UiLayout.Box(x,y,width,height).contains(mouseX,mouseY))
                Glass.tooltip(ctx,header.section.note(),mouseX,mouseY,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight());
        }
    }
}

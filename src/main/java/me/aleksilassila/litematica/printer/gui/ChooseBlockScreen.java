package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiTextFieldGeneric;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.PinYinSearchUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import java.util.Arrays;

/** Adaptive picker: one geometry model drives both drawing and input. */
public class ChooseBlockScreen extends GuiBase {
    public enum Category {
        ALL("all", id -> true),
        SELECTED("selectedTab", id -> true),
        STONE("stone", id -> has(id, "stone", "cobble", "brick", "deepslate", "blackstone", "basalt", "tuff", "calcite",
                "dripstone", "prismarine", "sandstone", "purpur", "andesite", "diorite", "granite", "concrete", "terracotta",
                "quartz", "mud", "moss", "smooth_", "chiseled_", "polished_", "cracked_")),
        WOOD("wood", id -> has(id, "log", "wood", "planks", "fence", "door", "trapdoor", "sign", "boat", "raft",
                "ladder", "bookshelf")),
        GLASS("glass", id -> has(id, "glass", "pane", "ice")),
        WOOL("wool", id -> has(id, "wool", "carpet", "banner", "bed")),
        REDSTONE("redstone", id -> has(id, "redstone", "piston", "observer", "repeater", "comparator", "dispenser", "dropper",
                "hopper", "rail", "button", "lever", "pressure_plate", "lamp", "target", "tripwire", "crafter", "sensor",
                "daylight", "note_block", "jukebox", "sculk", "tnt")),
        PLANT("plant", id -> has(id, "sapling", "leaves", "flower", "tulip", "grass", "fern", "vine", "mushroom", "cactus",
                "bamboo", "wheat", "carrot", "potato", "beetroot", "melon", "pumpkin", "kelp", "seagrass", "azalea",
                "lily", "cocoa", "sugar_cane", "wart", "chorus", "fungus", "roots", "sprouts", "bush", "petal", "coral")),
        ORE("ore", id -> has(id, "ore", "raw_", "ancient_debris", "iron_block", "gold_block", "copper_block",
                "diamond_block", "emerald_block", "lapis_block", "coal_block", "netherite_block", "amethyst", "copper_")),
        LIGHT("lighting", id -> has(id, "torch", "lantern", "candle", "glowstone", "shroomlight", "sea_lantern", "end_rod",
                "jack_o_lantern", "campfire", "beacon", "froglight", "fire", "copper_bulb", "lamp")),
        FUNCTION("utility", id -> has(id, "chest", "barrel", "furnace", "smoker", "blast", "crafting", "anvil", "cauldron",
                "cartography", "fletching", "grindstone", "loom", "smithing", "stonecutter", "lectern", "shulker_box",
                "composter", "enchanting", "spawner", "conduit", "bell", "respawn_anchor")),
        MISC("misc", id -> true);

        private final String label;
        private final Predicate<String> matcher;

        Category(String label, Predicate<String> matcher) {
            this.label = label;
            this.matcher = matcher;
        }

        public String label() {
            return text(this.label);
        }

        static boolean has(String path, String... keywords) {
            for (String keyword : keywords) {
                if (path.contains(keyword)) {
                    return true;
                }
            }
            return false;
        }
    }


    private record Hit(int id, UiLayout.Box box, String label, String hint, Glass.Tone tone, boolean enabled) {}
    private final List<Block> allBlocks = new ArrayList<>();
    private final List<Block> filtered = new ArrayList<>();
    private final LinkedHashSet<Block> selectedBlocks;
    private final List<String> rawEntries;
    private final Consumer<Set<Block>> onDone;
    private final @Nullable Runnable editText;
    private final boolean stateRules;
    private final boolean substitution;
    private final Map<Item,Integer> availableCounts = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private Category category=Category.ALL;
    private int shift, categoryStart, searchHeight;
    private GuiTextFieldGeneric searchBar;
    private UiLayout.Picker layout;
    private UiLayout.Box pageLabel, titleBox, selectionBox, searchTextBox;

    public ChooseBlockScreen(Set<Block> selected, Consumer<Set<Block>> onDone) {
        this(selected, new ArrayList<>(), onDone);
    }

    public ChooseBlockScreen(Set<Block> selected, List<String> rawEntries, Consumer<Set<Block>> onDone) {
        this(selected, rawEntries, onDone, null, true, false);
    }

    public ChooseBlockScreen(Set<Block> selected, List<String> rawEntries, Consumer<Set<Block>> onDone,
                             @Nullable Runnable editText, boolean stateRules, boolean substitution) {
        //#if MC >= 260200
        //$$ this.setParent(Minecraft.getInstance().gui.screen());
        //#else
        this.setParent(Minecraft.getInstance().screen);
        //#endif
        this.selectedBlocks = new LinkedHashSet<>(selected);
        this.rawEntries = rawEntries;
        this.onDone = onDone;
        this.editText = editText;
        this.stateRules = stateRules;
        this.substitution = substitution;
        BuiltInRegistries.BLOCK.forEach(this.allBlocks::add);
        this.recountInventory();
        this.refreshFilter("");
    }

    private void recountInventory() {
        this.availableCounts.clear();
        if (Minecraft.getInstance().player == null) {
            return;
        }
        Inventory inventory = Minecraft.getInstance().player.getInventory();
        for (ItemStack stack : InventoryUtils.getMainStacks(inventory)) {
            if (!stack.isEmpty()) {
                this.availableCounts.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        ItemStack offhand = Minecraft.getInstance().player.getOffhandItem();
        if (!offhand.isEmpty()) {
            this.availableCounts.merge(offhand.getItem(), offhand.getCount(), Integer::sum);
        }
    }

    private void refreshFilter(String text) {
        this.filtered.clear();
        String lower = text.toLowerCase(Locale.ROOT);
        if (this.category == Category.SELECTED) {
            for (Block block : this.selectedBlocks) {
                String id = BuiltInRegistries.BLOCK.getKey(block).toString();
                String rawName = block.getName().getString();
                if (text.isEmpty() || rawName.toLowerCase(Locale.ROOT).contains(lower) || id.contains(lower)
                        || PinYinSearchUtils.hasPinYin(rawName, text)) {
                    this.filtered.add(block);
                }
            }
            return;
        }
        for (Block block : this.allBlocks) {
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (BlockIconButton.previewItem(block) == Items.AIR || !this.category.matcher.test(path)) {
                continue;
            }
            String rawName = block.getName().getString();
            if (text.isEmpty() || rawName.toLowerCase(Locale.ROOT).contains(lower) || id.contains(lower)
                    || PinYinSearchUtils.hasPinYin(rawName, text)) {
                this.filtered.add(block);
            }
        }
    }


    private int pageCount() { return Math.max(1,(filtered.size()+layout.pageSize()-1)/layout.pageSize()); }
    private int desired(String label) { return Minecraft.getInstance().font.width(label)+16; }
    private void control(int id, UiLayout.Box box, String label, String hint, Glass.Tone tone, boolean enabled) {
        hits.add(new Hit(id,box,label,hint,tone,enabled));
    }
    private void tool(int id, UiLayout.Box box, String label, String hint) {
        control(id,box,label,hint,Glass.Tone.GHOST,true);
    }
    @Override
    public void initGui() {
        super.initGui(); hits.clear();
        layout=UiLayout.picker(getScreenWidth(),getScreenHeight());
        shift=Math.max(0,Math.min(shift,pageCount()-1));
        var head=layout.header();
        int clearWidth=Math.min(desired(text("clearShort")),head.w()/3);
        UiLayout.Box clear=new UiLayout.Box(head.right()-clearWidth,head.y(),clearWidth,head.h());
        control(205,clear,text("clearShort"),text("clear"),Glass.Tone.GHOST,!selectedBlocks.isEmpty());
        int badgeWidth=Math.min(desired(text("selection",selectedBlocks.size())),Math.max(1,(head.w()-clearWidth)/2));
        int titleWidth=Math.max(0,head.w()-clearWidth-badgeWidth-12);
        titleBox=new UiLayout.Box(head.x(),head.y(),titleWidth,head.h());
        selectionBox=new UiLayout.Box(titleBox.right()+6,head.y(),badgeWidth,head.h());

        var field=layout.search();
        int clearSearchWidth=Math.min(desired("×"),field.w()/3);
        UiLayout.Box clearSearch=new UiLayout.Box(field.right()-clearSearchWidth,field.y(),clearSearchWidth,field.h());
        tool(208,clearSearch,"×",text("clearSearch"));
        searchTextBox=new UiLayout.Box(field.x()+6,field.y(),Math.max(1,field.w()-clearSearchWidth-12),field.h());
        int searchWidth=searchTextBox.w();
        int fieldHeight=Math.max(1,Math.min(14,field.h()-4));
        if(searchBar==null || searchBar.getWidthWrapper()!=searchWidth || searchHeight!=fieldHeight) {
            searchHeight=fieldHeight;
            String query=searchBar==null?"":searchBar.getTextWrapper();
            searchBar=new GuiTextFieldGeneric(field.x()+6,field.y()+(field.h()-searchHeight)/2,searchWidth,searchHeight,Minecraft.getInstance().font);
            searchBar.setBordered(false); searchBar.setTextColor(Glass.TEXT); searchBar.setMaxLengthWrapper(512);
            searchBar.setTextWrapper(query);
        }
        searchBar.setXWrapper(field.x()+6); searchBar.setYWrapper(field.y()+(field.h()-searchHeight)/2);
        addTextField(searchBar,input->{refreshFilter(input.getTextWrapper());shift=0;initGui();return true;});
        buildCategories();
        int from=shift*layout.pageSize(), to=Math.min(filtered.size(),from+layout.pageSize());
        for(int i=from;i<to;i++) {
            Block block=filtered.get(i); UiLayout.Box box=layout.cell(i-from);
            BlockIconButton button=new BlockIconButton(block,availableCounts.getOrDefault(BlockIconButton.previewItem(block),0),
                    box.x(),box.y(),box.w(),box.h(),selectedBlocks.contains(block));
            addButton(button,(btn,mouse)->{
                if(!selectedBlocks.remove(block)) selectedBlocks.add(block);
                if(category==Category.SELECTED) refreshFilter(searchBar.getTextWrapper());
                initGui();
            });
        }
        buildFooter();
    }
    private void buildCategories() {
        var tabs=layout.tabs(); int arrow=Math.min(Math.max(desired("<"),desired(">")),tabs.w()/4);
        tool(209,new UiLayout.Box(tabs.x(),tabs.y(),arrow,tabs.h()),"<",text("previousCategories"));
        tool(210,new UiLayout.Box(tabs.right()-arrow,tabs.y(),arrow,tabs.h()),">",text("nextCategories"));
        int x=tabs.x()+arrow+4, end=tabs.right()-arrow-4;
        for(int i=categoryStart;i<Category.values().length;i++) {
            String label=Category.values()[i].label(); int w=Math.min(desired(label),end-x);
            if(w<=0) break;
            tool(100+i,new UiLayout.Box(x,tabs.y(),w,tabs.h()),label,label);
            x+=w+2;
            if(x>=end) break;
        }
    }
    private void buildFooter() {
        List<Integer> ids=new ArrayList<>(); List<String> labels=new ArrayList<>(), hints=new ArrayList<>();
        if(!substitution) {ids.add(200);labels.add(text("shortSelectPage"));hints.add(text("selectPage"));}
        if(stateRules) {ids.add(206);labels.add(text("shortRules"));hints.add(text("stateRules"));}
        if(editText!=null) {ids.add(207);labels.add(text("shortText"));hints.add(text("editText"));}
        String page=(shift+1)+" / "+pageCount();
        String cancel=MessageUtils.translatable("gui.cancel").getString(), done=MessageUtils.translatable("gui.done").getString();
        int total=labels.stream().mapToInt(this::desired).sum()+desired(page)+desired(cancel)+desired(done)+80;
        if(total>layout.footer().w()) {
            for(int i=0;i<labels.size();i++) labels.set(i,switch(ids.get(i)){case 200->"+";case 206->"=";default->"T";});
        }
        int n=ids.size(); int[] widths=new int[n+5];
        for(int i=0;i<n;i++) widths[i]=desired(labels.get(i));
        widths[n]=desired("<"); widths[n+1]=desired(page); widths[n+2]=desired(">");
        widths[n+3]=desired(cancel);widths[n+4]=desired(done);
        // The page cell absorbs free space, retaining safe gutters on both sides.
        int used=Arrays.stream(widths).sum()+4*(widths.length-1);
        widths[n+1]+=Math.max(0,layout.footer().w()-used);
        var boxes=UiLayout.row(layout.footer(),4,widths);
        for(int i=0;i<n;i++) tool(ids.get(i),boxes.get(i),labels.get(i),hints.get(i));
        control(203,boxes.get(n),"<",text("previousPage"),Glass.Tone.GHOST,shift>0);
        pageLabel=boxes.get(n+1);
        control(204,boxes.get(n+2),">",text("nextPage"),Glass.Tone.GHOST,shift+1<pageCount());
        control(202,boxes.get(n+3),cancel,cancel,Glass.Tone.SECONDARY,true);
        control(201,boxes.get(n+4),done,substitution?text("substitutionHint"):done,Glass.Tone.PRIMARY,!substitution||selectedBlocks.size()!=1);
    }
    @Override
    public boolean onMouseClicked(MouseButtonEvent event,boolean doubleClick) {
        //#if MC >= 260300
        //$$ if(event.input() == 1) {
        //#else
        if(event.button() == 0) {
        //#endif
            for(Hit hit:hits) {
                if(!hit.box().contains(event.x(),event.y())) continue;
                if(!hit.enabled()) return true;
                int id=hit.id();
                if(id>=100&&id<100+Category.values().length) {
                    category=Category.values()[id-100];shift=0;refreshFilter(searchBar.getTextWrapper());
                } else switch(id) {
                    case 200 -> {int from=shift*layout.pageSize();selectedBlocks.addAll(filtered.subList(from,Math.min(filtered.size(),from+layout.pageSize())));}
                    case 201 -> {onDone.accept(new LinkedHashSet<>(selectedBlocks));closeGui(true);return true;}
                    case 202 -> {closeGui(true);return true;}
                    case 203 -> shift--;
                    case 204 -> shift++;
                    case 205 -> {selectedBlocks.clear();refreshFilter(searchBar.getTextWrapper());}
                    case 206 -> {String matcher=selectedBlocks.isEmpty()?"":BuiltInRegistries.BLOCK.getKey(selectedBlocks.getLast()).toString();
                        GuiBase.openGui(new BlockNbtRuleScreen(matcher,"",rawEntries::add));return true;}
                    case 207 -> {if(!substitution||selectedBlocks.size()!=1) onDone.accept(new LinkedHashSet<>(selectedBlocks));editText.run();return true;}
                    case 208 -> {searchBar.setTextWrapper("");searchBar.setFocusedWrapper(true);shift=0;refreshFilter("");}
                    case 209 -> categoryStart=Math.max(0,categoryStart-1);
                    case 210 -> categoryStart=Math.min(Category.values().length-1,categoryStart+1);
                    default -> {}
                }
                initGui();return true;
            }
        }
        return super.onMouseClicked(event,doubleClick);
    }
    @Override
    public boolean onMouseScrolled(double x,double y,double horizontal,double vertical) {
        if(layout.tabs().contains(x,y)) categoryStart=Math.max(0,Math.min(Category.values().length-1,categoryStart-(int)Math.signum(vertical)));
        else shift=Math.max(0,Math.min(pageCount()-1,shift-(int)Math.signum(vertical)));
        initGui();return true;
    }
    @Override
    protected void drawScreenBackground(GuiContext ctx,int mouseX,int mouseY) {
        ctx.fill(0,0,getScreenWidth(),getScreenHeight(),0x78000000);
        Glass.panel(ctx,layout.panel());Glass.field(ctx,layout.search(),searchBar.isFocusedWrapper());
        var footer=layout.footer();ctx.fill(footer.x(),footer.y()-4,footer.right(),footer.y()-3,Glass.EDGE);
        for(Hit hit:hits) {
            boolean selected=hit.id()==100+category.ordinal();
            Glass.button(ctx,hit.box(),hit.label(),hit.tone(),hit.box().contains(mouseX,mouseY),hit.enabled());
            if(selected)ctx.fill(hit.box().x()+3,hit.box().bottom()-2,hit.box().right()-3,hit.box().bottom()-1,Glass.ACCENT);
        }
    }
    @Override
    protected void drawContents(GuiContext ctx,int mouseX,int mouseY,float partialTicks) {
        Glass.label(ctx,text("title"),titleBox,Glass.TEXT,false);
        Glass.label(ctx,text("selection",selectedBlocks.size()),selectionBox,Glass.ACCENT,false);
        if(searchBar.getTextWrapper().isEmpty()) Glass.label(ctx,text("search"),searchTextBox,Glass.MUTED,false);
        Glass.label(ctx,(shift+1)+" / "+pageCount(),pageLabel,Glass.MUTED,true);
        if(filtered.isEmpty()) Glass.label(ctx,text(category==Category.SELECTED?"emptySelection":"noMatches"),layout.grid(),Glass.MUTED,true);
        for(Hit hit:hits) if(hit.box().contains(mouseX,mouseY)) {Glass.tooltip(ctx,hit.hint(),mouseX,mouseY,getScreenWidth(),getScreenHeight());break;}
    }
    private static String text(String key,Object... args) {
        return MessageUtils.translatable("litematica_printer.gui.blocks."+key,args).getString();
    }
}

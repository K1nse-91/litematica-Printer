package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.config.ConfigManager;
import fi.dy.masa.malilib.config.IConfigStringList;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiTextFieldGeneric;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.utils.BlockNbtRule;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.IdentifierUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.PinYinSearchUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class BlockNbtRuleScreen extends GuiBase {
    private final Consumer<String> saveRule;
    private final Map<String,String> propertyValues=new LinkedHashMap<>();
    private final List<GuiTextFieldGeneric> valueFields=new ArrayList<>();
    private final List<String> visiblePaths=new ArrayList<>();
    private final List<UiLayout.Box> valueBoxes=new ArrayList<>();
    private final String initialMatcher;
    private GuiTextFieldGeneric matcherField;
    private int firstRow, rowCount;
    private UiLayout.Box panel, heading, matcherBox, helpBox, body, footer;
    private List<UiLayout.Box> buttons=List.of();

    public BlockNbtRuleScreen(IConfigStringList config, int index, String entry, Screen parent) {
        this(entry, parent, value -> {
            List<String> entries = new ArrayList<>(config.getStrings());
            if (index >= 0 && index < entries.size()) {
                entries.set(index, value);
                config.setStrings(entries);
                config.markDirty();
                config.setModified();
                ConfigManager.getInstance().onConfigsChanged(Reference.MOD_ID);
            }
        });
    }

    public BlockNbtRuleScreen(String matcher, String entry, Consumer<String> saveRule) {
        this(entry == null || entry.isBlank() ? matcher : entry, currentScreen(), saveRule);
    }

    private BlockNbtRuleScreen(String entry, @Nullable Screen parent, Consumer<String> saveRule) {
        this.saveRule = saveRule;
        BlockNbtRule rule = BlockNbtRule.parse(entry);
        BlockState target = findTarget(rule.blockMatcher());
        initialMatcher = rule.blockMatcher().isBlank() && target != null
                ? BlockUtils.getKeyString(target.getBlock()) : rule.blockMatcher();
        addProperties(target, propertyValues);
        for (BlockNbtRule.Condition condition : rule.conditions()) {
            propertyValues.put(condition.path(), condition.value() == null ? "" : condition.value());
        }
        this.title = text("editorTitle");
        setParent(parent);
    }

    @Nullable
    private static Screen currentScreen() {
        //#if MC >= 260200
        //$$ return Minecraft.getInstance().gui.screen();
        //#else
        return Minecraft.getInstance().screen;
        //#endif
    }

    private static void addProperties(@Nullable BlockState state, Map<String, String> values) {
        if (state != null) {
            for (var property : state.getProperties()) {
                values.putIfAbsent("state." + property.getName(), "");
            }
        }
    }

    @Nullable
    private static BlockState findTarget(String matcher) {
        if (!matcher.isBlank() && !matcher.contains(",") && !matcher.startsWith("#")) {
            try {
                var block = BlockUtils.getBlock(IdentifierUtils.of(matcher));
                if (block != null && block != Blocks.AIR) {
                    return block.defaultBlockState();
                }
            } catch (IllegalArgumentException ignored) {
                // A translated name is resolved from the nearby blocks below.
            }
        }
        Minecraft client = Minecraft.getInstance();
        var level = client.level;
        var player = client.player;
        if (level == null || player == null) {
            return null;
        }
        if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && PlayerUtils.isWithinBlockInteractionRange(player, hit.getBlockPos(), 0)) {
            BlockState aimed = level.getBlockState(hit.getBlockPos());
            if (matcher.isBlank() || PinYinSearchUtils.matchBlockName(matcher, aimed)) {
                return aimed;
            }
        }
        if (matcher.isBlank()) {
            return null;
        }
        int range = Math.min(8, (int) Math.ceil(player.blockInteractionRange()));
        for (BlockPos pos : BlockPos.betweenClosed(
                player.blockPosition().offset(-range, -range, -range),
                player.blockPosition().offset(range, range, range))) {
            if (PlayerUtils.isWithinBlockInteractionRange(player, pos, 0)) {
                BlockState nearby = level.getBlockState(pos);
                if (PinYinSearchUtils.matchBlockName(matcher, nearby)) {
                    return nearby;
                }
            }
        }
        return null;
    }


    private GuiTextFieldGeneric newField(UiLayout.Box box,String value) {
        int fieldHeight=Math.max(1,Math.min(14,box.h()));
        GuiTextFieldGeneric field=new GuiTextFieldGeneric(box.x()+5,box.y()+(box.h()-fieldHeight)/2,Math.max(1,box.w()-10),fieldHeight,this.font);
        field.setBordered(false);field.setTextColor(Glass.TEXT);field.setMaxLengthWrapper(512);field.setTextWrapper(value);
        addTextField(field,ignored->true);return field;
    }
    private void rememberValues() {
        for(int i=0;i<visiblePaths.size();i++) propertyValues.put(visiblePaths.get(i),valueFields.get(i).getTextWrapper());
    }
    @Override
    public void initGui() {
        rememberValues();String matcher=matcherField==null?initialMatcher:matcherField.getTextWrapper();
        super.initGui();
        var layout=UiLayout.picker(getScreenWidth(),getScreenHeight());
        panel=layout.panel();heading=layout.header();matcherBox=layout.search();helpBox=layout.tabs();body=layout.grid();footer=layout.footer();
        matcherField=newField(matcherBox,matcher);valueFields.clear();visiblePaths.clear();valueBoxes.clear();
        rowCount=Math.max(1,body.h()/24);
        firstRow=Math.max(0,Math.min(firstRow,Math.max(0,propertyValues.size()-rowCount)));
        var paths=new ArrayList<>(propertyValues.keySet());
        for(int i=firstRow;i<Math.min(paths.size(),firstRow+rowCount);i++) {
            String path=paths.get(i);visiblePaths.add(path);
            var row=row(i-firstRow);var value=new UiLayout.Box(row.x()+row.w()*2/5+4,row.y()+1,Math.max(1,row.w()*3/5-4),Math.max(1,row.h()-2));
            valueBoxes.add(value);
            GuiTextFieldGeneric field=newField(value,propertyValues.get(path));field.setHoverTooltip(path);valueFields.add(field);
        }
        String[] labels={text("refresh"),MessageUtils.translatable("gui.cancel").getString(),MessageUtils.translatable("litematica_printer.gui.save").getString()};
        int[] widths=java.util.Arrays.stream(labels).mapToInt(label->font.width(label)+16).toArray();
        widths[0]+=Math.max(0,footer.w()-java.util.Arrays.stream(widths).sum()-12);
        buttons=UiLayout.row(footer,6,widths);
    }
    private UiLayout.Box row(int index) {return new UiLayout.Box(body.x(),body.y()+index*body.h()/rowCount,body.w(),body.h()/rowCount);}
    @Override
    public boolean onMouseScrolled(double x,double y,double horizontal,double vertical) {
        if(body.contains(x,y)&&vertical!=0) {
            rememberValues();firstRow=Math.max(0,Math.min(firstRow-(int)Math.signum(vertical),Math.max(0,propertyValues.size()-rowCount)));
            initGui();return true;
        }
        return super.onMouseScrolled(x,y,horizontal,vertical);
    }
    private void refreshProperties() {
        rememberValues();Map<String,String> values=new LinkedHashMap<>();
        BlockNbtRule typed=BlockNbtRule.parse(matcherField.getTextWrapper().trim());
        addProperties(findTarget(typed.blockMatcher()),values);
        values.replaceAll((path,value)->propertyValues.getOrDefault(path,value));
        for(var condition:typed.conditions()) values.put(condition.path(),condition.value()==null?"":condition.value());
        propertyValues.clear();propertyValues.putAll(values);visiblePaths.clear();valueFields.clear();firstRow=0;initGui();
    }
    @Override
    public boolean onMouseClicked(MouseButtonEvent event,boolean doubleClick) {
        //#if MC >= 260300
        //$$ if(event.input() == 1) {
        //#else
        if(event.button() == 0) {
        //#endif
            if(buttons.get(0).contains(event.x(),event.y())) {refreshProperties();return true;}
            if(buttons.get(1).contains(event.x(),event.y())) {closeGui(true);return true;}
            if(buttons.get(2).contains(event.x(),event.y())) {save();return true;}
        }
        return super.onMouseClicked(event,doubleClick);
    }
    private void save() {
        String input = matcherField.getTextWrapper().trim();
        if (input.isBlank()) {
            matcherField.setFocusedWrapper(true);
            return;
        }
        BlockNbtRule typed = BlockNbtRule.parse(input);
        rememberValues();
        Map<String, String> conditions = new LinkedHashMap<>();
        for (var condition : typed.conditions()) {
            conditions.put(condition.path(), condition.value());
        }
        propertyValues.forEach((path, value) -> {
            if (!value.isBlank()) conditions.put(path, value.trim());
        });
        saveRule.accept(new BlockNbtRule(typed.blockMatcher(), conditions.entrySet().stream()
                .map(entry -> new BlockNbtRule.Condition(entry.getKey(), entry.getValue())).toList()).encode());
        closeGui(true);
    }


    @Override
    protected void drawScreenBackground(GuiContext ctx,int mouseX,int mouseY) {
        ctx.fill(0,0,getScreenWidth(),getScreenHeight(),0x78000000);Glass.panel(ctx,panel);
        Glass.field(ctx,matcherBox,matcherField.isFocusedWrapper());
        for(int i=0;i<valueFields.size();i++) {
            Glass.field(ctx,valueBoxes.get(i),valueFields.get(i).isFocusedWrapper());
        }
        String[] labels={text("refresh"),MessageUtils.translatable("gui.cancel").getString(),MessageUtils.translatable("litematica_printer.gui.save").getString()};
        for(int i=0;i<buttons.size();i++) Glass.button(ctx,buttons.get(i),labels[i],i==2?Glass.Tone.PRIMARY:i==1?Glass.Tone.SECONDARY:Glass.Tone.GHOST,buttons.get(i).contains(mouseX,mouseY),true);
    }
    @Override
    protected void drawContents(GuiContext ctx,int mouseX,int mouseY,float partialTicks) {
        if(propertyValues.size()>rowCount) {
            String position=(firstRow+1)+"–"+Math.min(propertyValues.size(),firstRow+rowCount)+" / "+propertyValues.size();
            int counterWidth=ctx.fontRenderer().width(position)+8;
            var headings=UiLayout.row(heading,6,Math.max(1,heading.w()-counterWidth-6),counterWidth);
            Glass.label(ctx,title,headings.get(0),Glass.TEXT,false);Glass.label(ctx,position,headings.get(1),Glass.MUTED,true);
        } else Glass.label(ctx,title,heading,Glass.TEXT,false);
        Glass.label(ctx,text("conditionHint"),helpBox,Glass.MUTED,false);
        if(matcherField.getTextWrapper().isEmpty()) Glass.label(ctx,text("matcherHint"),matcherBox.inset(5),Glass.MUTED,false);
        for(int i=0;i<visiblePaths.size();i++) {
            String path=visiblePaths.get(i),name=path.startsWith("state.")?path.substring(6):path;
            var row=row(i);var label=new UiLayout.Box(row.x(),row.y(),Math.max(0,row.w()*2/5-4),row.h());
            Glass.label(ctx,name,label,Glass.TEXT,false);
            if(label.contains(mouseX,mouseY)) Glass.tooltip(ctx,path,mouseX,mouseY,getScreenWidth(),getScreenHeight());
        }
        if(propertyValues.isEmpty()) Glass.label(ctx,text("noProperties"),body,Glass.MUTED,true);
        if(buttons.get(0).contains(mouseX,mouseY)) Glass.tooltip(ctx,text("refreshHint"),mouseX,mouseY,getScreenWidth(),getScreenHeight());
    }
    private static String text(String key) {return MessageUtils.translatable("litematica_printer.gui.nbt."+key).getString();}
}

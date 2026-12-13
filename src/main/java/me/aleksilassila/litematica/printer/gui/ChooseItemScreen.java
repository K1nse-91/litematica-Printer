package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiTextFieldGeneric;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.gui.ChooseBlockScreen.Category;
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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 通用极简物品选择器（方块与非方块物品通用，沿用同一套 UiLayout + Glass 几何规范）。 */
public class ChooseItemScreen extends GuiBase {
    private record Hit(int id, UiLayout.Box box, String label, String hint, Glass.Tone tone, boolean enabled) {}

    private final List<Item> allItems = new ArrayList<>();
    private final List<Item> filtered = new ArrayList<>();
    private final LinkedHashSet<Item> selectedItems;
    private final Consumer<Set<Item>> onDone;
    private final @Nullable Runnable editText;
    private final Map<Item, Integer> availableCounts = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private Category category = Category.ALL;
    private int shift, categoryStart, searchHeight;
    private GuiTextFieldGeneric searchBar;
    private UiLayout.Picker layout;
    private UiLayout.Box pageLabel, titleBox, selectionBox, searchTextBox;

    public ChooseItemScreen(Set<Item> selected, Consumer<Set<Item>> onDone, @Nullable Runnable editText) {
        //#if MC >= 260200
        //$$ var gui = Minecraft.getInstance().gui;
        //$$ this.setParent(gui == null ? null : gui.screen());
        //#else
        this.setParent(Minecraft.getInstance().screen);
        //#endif
        this.selectedItems = new LinkedHashSet<>(selected);
        this.onDone = onDone;
        this.editText = editText;
        for (Item item : BuiltInRegistries.ITEM) {
            if (item != Items.AIR) {
                this.allItems.add(item);
            }
        }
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
            for (Item item : this.selectedItems) {
                if (item == Items.AIR) continue;
                if (matchesQuery(item, text, lower)) {
                    this.filtered.add(item);
                }
            }
            return;
        }
        for (Item item : this.allItems) {
            String path = BuiltInRegistries.ITEM.getKey(item).getPath();
            if (!matchesCategory(this.category, path)) {
                continue;
            }
            if (matchesQuery(item, text, lower)) {
                this.filtered.add(item);
            }
        }
    }

    private static boolean matchesCategory(Category category, String path) {
        return switch (category) {
            case ALL, SELECTED, MISC -> true;
            case STONE -> Category.has(path, "stone", "cobble", "brick", "deepslate", "blackstone", "basalt", "tuff",
                    "calcite", "dripstone", "prismarine", "sandstone", "purpur", "andesite", "diorite", "granite",
                    "concrete", "terracotta", "quartz", "mud", "moss", "smooth_", "chiseled_", "polished_", "cracked_");
            case WOOD -> Category.has(path, "log", "wood", "planks", "fence", "door", "trapdoor", "sign", "boat", "raft",
                    "ladder", "bookshelf");
            case GLASS -> Category.has(path, "glass", "pane", "ice");
            case WOOL -> Category.has(path, "wool", "carpet", "banner", "bed");
            case REDSTONE -> Category.has(path, "redstone", "piston", "observer", "repeater", "comparator", "dispenser",
                    "dropper", "hopper", "rail", "button", "lever", "pressure_plate", "lamp", "target", "tripwire",
                    "crafter", "sensor", "daylight", "note_block", "jukebox", "sculk", "tnt");
            case PLANT -> Category.has(path, "sapling", "leaves", "flower", "tulip", "grass", "fern", "vine", "mushroom",
                    "cactus", "bamboo", "wheat", "carrot", "potato", "beetroot", "melon", "pumpkin", "kelp",
                    "seagrass", "azalea", "lily", "cocoa", "sugar_cane", "wart", "chorus", "fungus", "roots",
                    "sprouts", "bush", "petal", "coral", "seeds");
            case ORE -> Category.has(path, "ore", "raw_", "ancient_debris", "iron_", "gold_", "copper_", "diamond_",
                    "emerald_", "lapis_", "coal", "netherite_", "amethyst", "ingot", "nugget");
            case LIGHT -> Category.has(path, "torch", "lantern", "candle", "glowstone", "shroomlight", "sea_lantern",
                    "end_rod", "jack_o_lantern", "campfire", "beacon", "froglight", "fire", "copper_bulb", "lamp");
            case FUNCTION -> Category.has(path, "chest", "barrel", "furnace", "smoker", "blast", "crafting", "anvil",
                    "cauldron", "cartography", "fletching", "grindstone", "loom", "smithing", "stonecutter", "lectern",
                    "shulker_box", "composter", "enchanting", "spawner", "conduit", "bell", "respawn_anchor", "bucket");
        };
    }

    private static boolean matchesQuery(Item item, String text, String lower) {
        if (text.isEmpty()) return true;
        String id = BuiltInRegistries.ITEM.getKey(item).toString();
        String rawName = item.getDefaultInstance().getHoverName().getString();
        return rawName.toLowerCase(Locale.ROOT).contains(lower) || id.contains(lower)
                || PinYinSearchUtils.hasPinYin(rawName, text);
    }

    private int pageCount() {
        return Math.max(1, (this.filtered.size() + this.layout.pageSize() - 1) / this.layout.pageSize());
    }

    private int desired(String label) {
        return Minecraft.getInstance().font.width(label) + 16;
    }

    private void control(int id, UiLayout.Box box, String label, String hint, Glass.Tone tone, boolean enabled) {
        this.hits.add(new Hit(id, box, label, hint, tone, enabled));
    }

    private void tool(int id, UiLayout.Box box, String label, String hint) {
        control(id, box, label, hint, Glass.Tone.GHOST, true);
    }

    @Override
    public void initGui() {
        super.initGui();
        this.hits.clear();
        this.layout = UiLayout.picker(this.getScreenWidth(), this.getScreenHeight());
        this.shift = Math.max(0, Math.min(this.shift, this.pageCount() - 1));
        var head = this.layout.header();
        int clearWidth = Math.min(desired(text("clearShort")), head.w() / 3);
        UiLayout.Box clear = new UiLayout.Box(head.right() - clearWidth, head.y(), clearWidth, head.h());
        control(205, clear, text("clearShort"), text("clear"), Glass.Tone.GHOST, !this.selectedItems.isEmpty());
        int badgeWidth = Math.min(desired(text("selection", this.selectedItems.size())), Math.max(1, (head.w() - clearWidth) / 2));
        int titleWidth = Math.max(0, head.w() - clearWidth - badgeWidth - 12);
        this.titleBox = new UiLayout.Box(head.x(), head.y(), titleWidth, head.h());
        this.selectionBox = new UiLayout.Box(this.titleBox.right() + 6, head.y(), badgeWidth, head.h());

        var field = this.layout.search();
        int clearSearchWidth = Math.min(desired("×"), field.w() / 3);
        UiLayout.Box clearSearch = new UiLayout.Box(field.right() - clearSearchWidth, field.y(), clearSearchWidth, field.h());
        tool(208, clearSearch, "×", text("clearSearch"));
        this.searchTextBox = new UiLayout.Box(field.x() + 6, field.y(), Math.max(1, field.w() - clearSearchWidth - 12), field.h());
        int searchWidth = this.searchTextBox.w();
        int fieldHeight = Math.max(1, Math.min(14, field.h() - 4));
        if (this.searchBar == null || this.searchBar.getWidthWrapper() != searchWidth || this.searchHeight != fieldHeight) {
            this.searchHeight = fieldHeight;
            String query = this.searchBar == null ? "" : this.searchBar.getTextWrapper();
            this.searchBar = new GuiTextFieldGeneric(field.x() + 6, field.y() + (field.h() - this.searchHeight) / 2,
                    searchWidth, this.searchHeight, Minecraft.getInstance().font);
            this.searchBar.setBordered(false);
            this.searchBar.setTextColor(Glass.TEXT);
            this.searchBar.setMaxLengthWrapper(512);
            this.searchBar.setTextWrapper(query);
        }
        this.searchBar.setXWrapper(field.x() + 6);
        this.searchBar.setYWrapper(field.y() + (field.h() - this.searchHeight) / 2);
        this.addTextField(this.searchBar, input -> {
            this.refreshFilter(input.getTextWrapper());
            this.shift = 0;
            this.initGui();
            return true;
        });

        this.buildCategories();
        int from = this.shift * this.layout.pageSize();
        int to = Math.min(this.filtered.size(), from + this.layout.pageSize());
        for (int i = from; i < to; i++) {
            Item item = this.filtered.get(i);
            UiLayout.Box box = this.layout.cell(i - from);
            ItemIconButton button = new ItemIconButton(item, this.availableCounts.getOrDefault(item, 0),
                    box.x(), box.y(), box.w(), box.h(), this.selectedItems.contains(item));
            this.addButton(button, (btn, mouse) -> {
                if (!this.selectedItems.remove(item)) {
                    this.selectedItems.add(item);
                }
                if (this.category == Category.SELECTED) {
                    this.refreshFilter(this.searchBar.getTextWrapper());
                }
                this.initGui();
            });
        }
        this.buildFooter();
    }

    private void buildCategories() {
        var tabs = this.layout.tabs();
        int arrow = Math.min(Math.max(desired("<"), desired(">")), tabs.w() / 4);
        tool(209, new UiLayout.Box(tabs.x(), tabs.y(), arrow, tabs.h()), "<", text("previousCategories"));
        tool(210, new UiLayout.Box(tabs.right() - arrow, tabs.y(), arrow, tabs.h()), ">", text("nextCategories"));
        int x = tabs.x() + arrow + 4;
        int end = tabs.right() - arrow - 4;
        for (int i = this.categoryStart; i < Category.values().length; i++) {
            String label = Category.values()[i].label();
            int w = Math.min(desired(label), end - x);
            if (w <= 0) break;
            tool(100 + i, new UiLayout.Box(x, tabs.y(), w, tabs.h()), label, label);
            x += w + 2;
            if (x >= end) break;
        }
    }

    private void buildFooter() {
        List<Integer> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<String> hints = new ArrayList<>();
        ids.add(200);
        labels.add(text("shortSelectPage"));
        hints.add(text("selectPage"));
        if (this.editText != null) {
            ids.add(207);
            labels.add(text("shortText"));
            hints.add(text("editText"));
        }
        String page = (this.shift + 1) + " / " + this.pageCount();
        String cancel = MessageUtils.translatable("gui.cancel").getString();
        String done = MessageUtils.translatable("gui.done").getString();
        int total = labels.stream().mapToInt(this::desired).sum() + desired(page) + desired(cancel) + desired(done) + 80;
        if (total > this.layout.footer().w()) {
            for (int i = 0; i < labels.size(); i++) {
                labels.set(i, ids.get(i) == 200 ? "+" : "T");
            }
        }
        int n = ids.size();
        int[] widths = new int[n + 5];
        for (int i = 0; i < n; i++) {
            widths[i] = desired(labels.get(i));
        }
        widths[n] = desired("<");
        widths[n + 1] = desired(page);
        widths[n + 2] = desired(">");
        widths[n + 3] = desired(cancel);
        widths[n + 4] = desired(done);
        int used = Arrays.stream(widths).sum() + 4 * (widths.length - 1);
        widths[n + 1] += Math.max(0, this.layout.footer().w() - used);
        var boxes = UiLayout.row(this.layout.footer(), 4, widths);
        for (int i = 0; i < n; i++) {
            tool(ids.get(i), boxes.get(i), labels.get(i), hints.get(i));
        }
        control(203, boxes.get(n), "<", text("previousPage"), Glass.Tone.GHOST, this.shift > 0);
        this.pageLabel = boxes.get(n + 1);
        control(204, boxes.get(n + 2), ">", text("nextPage"), Glass.Tone.GHOST, this.shift + 1 < this.pageCount());
        control(202, boxes.get(n + 3), cancel, cancel, Glass.Tone.SECONDARY, true);
        control(201, boxes.get(n + 4), done, done, Glass.Tone.PRIMARY, true);
    }

    @Override
    public boolean onMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        //#if MC >= 260300
        //$$ if (event.input() == 1) {
        //#else
        if (event.button() == 0) {
        //#endif
            for (Hit hit : this.hits) {
                if (!hit.box().contains(event.x(), event.y())) continue;
                if (!hit.enabled()) return true;
                int id = hit.id();
                if (id >= 100 && id < 100 + Category.values().length) {
                    this.category = Category.values()[id - 100];
                    this.shift = 0;
                    this.refreshFilter(this.searchBar.getTextWrapper());
                } else switch (id) {
                    case 200 -> {
                        int from = this.shift * this.layout.pageSize();
                        this.selectedItems.addAll(this.filtered.subList(from, Math.min(this.filtered.size(), from + this.layout.pageSize())));
                    }
                    case 201 -> {
                        this.onDone.accept(new LinkedHashSet<>(this.selectedItems));
                        this.closeGui(true);
                        return true;
                    }
                    case 202 -> {
                        this.closeGui(true);
                        return true;
                    }
                    case 203 -> this.shift--;
                    case 204 -> this.shift++;
                    case 205 -> {
                        this.selectedItems.clear();
                        this.refreshFilter(this.searchBar.getTextWrapper());
                    }
                    case 207 -> {
                        this.onDone.accept(new LinkedHashSet<>(this.selectedItems));
                        if (this.editText != null) {
                            this.editText.run();
                        }
                        return true;
                    }
                    case 208 -> {
                        this.searchBar.setTextWrapper("");
                        this.searchBar.setFocusedWrapper(true);
                        this.shift = 0;
                        this.refreshFilter("");
                    }
                    case 209 -> this.categoryStart = Math.max(0, this.categoryStart - 1);
                    case 210 -> this.categoryStart = Math.min(Category.values().length - 1, this.categoryStart + 1);
                    default -> {}
                }
                this.initGui();
                return true;
            }
        }
        return super.onMouseClicked(event, doubleClick);
    }

    @Override
    public boolean onMouseScrolled(double x, double y, double horizontal, double vertical) {
        if (this.layout.tabs().contains(x, y)) {
            this.categoryStart = Math.max(0, Math.min(Category.values().length - 1, this.categoryStart - (int) Math.signum(vertical)));
        } else {
            this.shift = Math.max(0, Math.min(this.pageCount() - 1, this.shift - (int) Math.signum(vertical)));
        }
        this.initGui();
        return true;
    }

    @Override
    protected void drawScreenBackground(GuiContext ctx, int mouseX, int mouseY) {
        ctx.fill(0, 0, this.getScreenWidth(), this.getScreenHeight(), 0x78000000);
        Glass.panel(ctx, this.layout.panel());
        Glass.field(ctx, this.layout.search(), this.searchBar.isFocusedWrapper());
        var footer = this.layout.footer();
        ctx.fill(footer.x(), footer.y() - 4, footer.right(), footer.y() - 3, Glass.EDGE);
        for (Hit hit : this.hits) {
            boolean selected = hit.id() == 100 + this.category.ordinal();
            Glass.button(ctx, hit.box(), hit.label(), hit.tone(), hit.box().contains(mouseX, mouseY), hit.enabled());
            if (selected) {
                ctx.fill(hit.box().x() + 3, hit.box().bottom() - 2, hit.box().right() - 3, hit.box().bottom() - 1, Glass.ACCENT);
            }
        }
    }

    @Override
    protected void drawContents(GuiContext ctx, int mouseX, int mouseY, float partialTicks) {
        Glass.label(ctx, MessageUtils.translatable("litematica_printer.gui.items.title").getString(), this.titleBox, Glass.TEXT, false);
        Glass.label(ctx, text("selection", this.selectedItems.size()), this.selectionBox, Glass.ACCENT, false);
        if (this.searchBar.getTextWrapper().isEmpty()) {
            Glass.label(ctx, text("search"), this.searchTextBox, Glass.MUTED, false);
        }
        Glass.label(ctx, (this.shift + 1) + " / " + this.pageCount(), this.pageLabel, Glass.MUTED, true);
        if (this.filtered.isEmpty()) {
            Glass.label(ctx, text(this.category == Category.SELECTED ? "emptySelection" : "noMatches"), this.layout.grid(), Glass.MUTED, true);
        }
        for (Hit hit : this.hits) {
            if (hit.box().contains(mouseX, mouseY)) {
                Glass.tooltip(ctx, hit.hint(), mouseX, mouseY, this.getScreenWidth(), this.getScreenHeight());
                break;
            }
        }
    }

    private static String text(String key, Object... args) {
        return MessageUtils.translatable("litematica_printer.gui.blocks." + key, args).getString();
    }
}

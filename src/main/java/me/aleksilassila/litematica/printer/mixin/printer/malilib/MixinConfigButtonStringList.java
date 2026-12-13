package me.aleksilassila.litematica.printer.mixin.printer.malilib;

import fi.dy.masa.malilib.config.ConfigManager;
import fi.dy.masa.malilib.config.IConfigStringList;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiStringListEdit;
import fi.dy.masa.malilib.gui.button.ConfigButtonStringList;
import fi.dy.masa.malilib.gui.interfaces.IConfigGui;
import me.aleksilassila.litematica.printer.gui.ChooseBlockScreen;
import me.aleksilassila.litematica.printer.gui.ChooseItemScreen;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.IdentifierUtils;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 拦截字符串列表配置按钮的点击，把方块类名单配置改成可视化方块选择界面。
 */
@Mixin(value = ConfigButtonStringList.class, remap = false)
public abstract class MixinConfigButtonStringList {
    /** 所有应使用可视化方块选择界面的名单配置名 */
    private static final Set<String> BLOCK_LIST_CONFIGS = Set.of(
            "breakWhitelist", "breakBlacklist",
            "breakVeilList",
            "breakFluidList",
            "excavateWhitelist", "excavateBlacklist",
            "bedrockBlockList",
            "fillBlockList",
            "fluidReplaceBlockList", "fluidList",
            "printSkipList",
            "printReplaceableList",
            "printScanWhitelistList",
            "printSubstituteList",
            "printAutoFillComposterWhitelist",
            "walkScanWhitelistList",
            "renderOnlyBlockList"
    );

    private static final Set<String> ITEM_OR_EXACT_LIST_CONFIGS = Set.of(
            "fillBlockList", "fluidReplaceBlockList", "printAutoFillComposterWhitelist",
            "renderOnlyBlockList", "printSubstituteList"
    );

    /** 应使用通用物品选择界面的名单配置名（包含方块与非方块物品） */
    private static final Set<String> ITEM_LIST_CONFIGS = Set.of(
            "autoManageWhitelist", "autoManageBlacklist"
    );

    @Shadow
    private IConfigStringList config;

    @Shadow
    private IConfigGui configGui;

    @Shadow
    public abstract void updateDisplayString();

    @Inject(method = "onMouseClickedImpl", at = @At("HEAD"), cancellable = true)
    private void litematica_printer$openBlockList(MouseButtonEvent click, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        String name = this.config.getName();
        //#if MC >= 260200
        //$$ var parent = me.aleksilassila.litematica.printer.Reference.MINECRAFT.gui.screen();
        //#else
        var parent = me.aleksilassila.litematica.printer.Reference.MINECRAFT.screen;
        //#endif
        if (ITEM_LIST_CONFIGS.contains(name)) {
            Set<Item> selectedItems = new LinkedHashSet<>();
            List<String> rawEntries = new ArrayList<>();
            for (String id : this.config.getStrings()) {
                Item item = litematica_printer$resolveItem(id);
                if (item != null) {
                    selectedItems.add(item);
                } else {
                    rawEntries.add(id);
                }
            }
            GuiBase.openGui(new ChooseItemScreen(selectedItems, items -> {
                List<String> ids = new ArrayList<>();
                for (Item item : items) {
                    ids.add(BuiltInRegistries.ITEM.getKey(item).toString());
                }
                ids.addAll(rawEntries);
                this.config.setStrings(ids);
                ConfigManager.getInstance().onConfigsChanged(this.configGui.getModId());
                this.updateDisplayString();
            }, () -> GuiBase.openGui(new GuiStringListEdit(this.config, this.configGui, null, parent))));
            cir.setReturnValue(true);
            return;
        }
        if (!BLOCK_LIST_CONFIGS.contains(name)) {
            return;
        }

        boolean substitution = name.equals("printSubstituteList");
        Set<Block> selected = new LinkedHashSet<>();
        List<String> rawEntries = new ArrayList<>();
        for (String id : this.config.getStrings()) {
            Block block = substitution ? null : litematica_printer$resolveBlock(id);
            if (block != null) {
                selected.add(block);
            } else {
                rawEntries.add(id);
            }
        }

        GuiBase.openGui(new ChooseBlockScreen(selected, rawEntries, blocks -> {
            List<String> ids = new ArrayList<>();
            if (!substitution) {
                for (Block block : blocks) {
                    ids.add(BlockUtils.getKeyString(block));
                }
            } else if (blocks.size() >= 2) {
                var names = new ArrayList<>(blocks.stream().map(BlockUtils::getKeyString).toList());
                String target = names.removeLast();
                ids.add(String.join(",", names) + " -> " + target);
            }
            ids.addAll(rawEntries);
            this.config.setStrings(ids);
            ConfigManager.getInstance().onConfigsChanged(this.configGui.getModId());
            this.updateDisplayString();
        }, () -> GuiBase.openGui(new GuiStringListEdit(this.config, this.configGui, null, parent)),
                !ITEM_OR_EXACT_LIST_CONFIGS.contains(name), substitution));

        cir.setReturnValue(true);
    }

    /** 仅解析纯方块 ID；标签、方块状态、中文名、包含匹配等一律视为原始条目保留 */
    private static Block litematica_printer$resolveBlock(String entry) {
        if (entry == null || entry.isEmpty()
                || entry.startsWith("#") || entry.startsWith("@") || entry.contains("[") || entry.contains(",") || entry.contains(" ")) {
            return null;
        }
        try {
            Block block = BlockUtils.getBlock(IdentifierUtils.of(entry));
            return block == Blocks.AIR ? null : block;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 仅解析纯物品 ID；标签、中文名、包含匹配等保留在 rawEntries */
    private static Item litematica_printer$resolveItem(String entry) {
        if (entry == null || entry.isEmpty()
                || entry.startsWith("#") || entry.startsWith("@") || entry.contains("[") || entry.contains(",") || entry.contains(" ")) {
            return null;
        }
        try {
            var id = IdentifierUtils.of(entry);
            //#if MC > 12101
            Item item = BuiltInRegistries.ITEM.getValue(id);
            //#else
            //$$ Item item = BuiltInRegistries.ITEM.get(id);
            //#endif
            return item == Items.AIR ? null : item;
        } catch (Exception ignored) {
            return null;
        }
    }
}

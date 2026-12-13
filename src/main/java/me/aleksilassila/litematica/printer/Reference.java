package me.aleksilassila.litematica.printer;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.ComposterBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;

/**
 * 模组核心常量引用类
 * 集中管理模组的全局固定值，避免硬编码和拼写错误
 */
public class Reference {
    public static final Minecraft MINECRAFT = Minecraft.getInstance();
    public static final String MOD_ID = "litematica_printer";
    public static final String FABRIC_MOD_ID = "litematica-printer";
    public static final String MOD_NAME = "Litematica Printer";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static volatile Item[] compostableItems;

    /** 惰性构建可堆肥物品列表：避免 Reference 类加载阶段（注册表组件尚未绑定）过早构造 ItemStack */
    public static Item[] getCompostableItems() {
        Item[] items = compostableItems;
        if (items == null) {
            //#if MC >= 260300
            //$$ items = buildCompostableItems();
            //#else
            items = Arrays.stream(ComposterBlock.COMPOSTABLES.keySet().toArray(ItemLike[]::new))
                    .map(ItemLike::asItem)
                    .toArray(Item[]::new);
            //#endif
            compostableItems = items;
        }
        return items;
    }

    //#if MC >= 260300
    //$$ // 26.3 起堆肥能力改为数据组件（ComposterBlock.COMPOSTABLES 已移除），遍历物品注册表按组件筛选
    //$$ private static Item[] buildCompostableItems() {
    //$$     java.util.List<Item> list = new java.util.ArrayList<>();
    //$$     for (Item item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
    //$$         if (new net.minecraft.world.item.ItemStack(item).has(net.minecraft.core.component.DataComponents.COMPOSTABLE)) {
    //$$             list.add(item);
    //$$         }
    //$$     }
    //$$     return list.toArray(new Item[0]);
    //$$ }
    //#endif
    public static final Item[] HOE_ITEMS = {Items.DIAMOND_HOE, Items.IRON_HOE, Items.GOLDEN_HOE, Items.NETHERITE_HOE, Items.STONE_HOE, Items.WOODEN_HOE};
    public static final Item[] SHOVEL_ITEMS = {Items.DIAMOND_SHOVEL, Items.IRON_SHOVEL, Items.GOLDEN_SHOVEL, Items.NETHERITE_SHOVEL, Items.STONE_SHOVEL, Items.WOODEN_SHOVEL};
    public static final Item[] AXE_ITEMS = {Items.DIAMOND_AXE, Items.IRON_AXE, Items.GOLDEN_AXE, Items.NETHERITE_AXE, Items.STONE_AXE, Items.WOODEN_AXE};
}

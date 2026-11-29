package me.K1nse_.litematica.printer.utils;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

public class CooldownUtils {
    public static CooldownUtils INSTANCE = new CooldownUtils();

    private final Map<String, Map<Identifier, Long2IntOpenHashMap>> cooldownMap = new HashMap<>();

    /**
     * 冷却刻数递减核心方法（可抽离到玩家交互最顶层统一调用，无任何业务依赖）
     * 使用 primitive Long2IntOpenHashMap 避免高频查询/更新时的对象与装箱分配。
     */
    public void tick() {
        if (!ConfigUtils.isEnable()) {
            if (!this.cooldownMap.isEmpty()) {
                this.cooldownMap.clear();
            }
            return;
        }
        if (this.cooldownMap.isEmpty()) {
            return;
        }
        for (Map<Identifier, Long2IntOpenHashMap> byDim : this.cooldownMap.values()) {
            for (Long2IntOpenHashMap map : byDim.values()) {
                if (map.isEmpty()) {
                    continue;
                }
                ObjectIterator<Long2IntMap.Entry> it = map.long2IntEntrySet().fastIterator();
                while (it.hasNext()) {
                    Long2IntMap.Entry entry = it.next();
                    int remaining = entry.getIntValue() - 1;
                    if (remaining <= 0) {
                        it.remove();
                    } else {
                        entry.setValue(remaining);
                    }
                }
            }
        }
    }

    /**
     * 设置冷却
     */
    public void setCooldown(ClientLevel level, String type, BlockPos pos, int cooldownTicks) {
        if (cooldownTicks <= 0 || level == null || type == null || pos == null) return;
        Identifier dimension = level.dimension().identifier();
        Map<Identifier, Long2IntOpenHashMap> byDim = this.cooldownMap.computeIfAbsent(type, k -> new HashMap<>());
        Long2IntOpenHashMap map = byDim.computeIfAbsent(dimension, k -> new Long2IntOpenHashMap());
        map.put(pos.asLong(), cooldownTicks);
    }

    /**
     * 判断指定方块是否处于冷却中
     *
     * @return true=冷却中，false=未冷却/无冷却
     */
    public boolean isOnCooldown(ClientLevel level, String type, BlockPos pos) {
        if (level == null || type == null || pos == null) return false;
        Map<Identifier, Long2IntOpenHashMap> byDim = this.cooldownMap.get(type);
        if (byDim == null) return false;
        Long2IntOpenHashMap map = byDim.get(level.dimension().identifier());
        return map != null && map.containsKey(pos.asLong());
    }

    /**
     * 手动移除指定方块的冷却（强制取消冷却）
     */
    public void removeCooldown(ClientLevel level, String type, BlockPos pos) {
        if (level == null || type == null || pos == null) return;
        Map<Identifier, Long2IntOpenHashMap> byDim = this.cooldownMap.get(type);
        if (byDim == null) return;
        Long2IntOpenHashMap map = byDim.get(level.dimension().identifier());
        if (map != null) {
            map.remove(pos.asLong());
        }
    }

    /**
     * 获取指定方块的剩余冷却刻数
     *
     * @return 剩余冷却刻数，未冷却则返回0
     */
    public int getRemainingCooldown(ClientLevel level, String type, BlockPos pos) {
        if (level == null || type == null || pos == null) return 0;
        Map<Identifier, Long2IntOpenHashMap> byDim = this.cooldownMap.get(type);
        if (byDim == null) return 0;
        Long2IntOpenHashMap map = byDim.get(level.dimension().identifier());
        return map == null ? 0 : map.get(pos.asLong());
    }

    /**
     * 清空指定维度的所有冷却数据
     */
    public void clearDimensionCooldowns(ClientLevel level) {
        if (level == null) return;
        Identifier dimension = level.dimension().identifier();
        for (Map<Identifier, Long2IntOpenHashMap> byDim : this.cooldownMap.values()) {
            byDim.remove(dimension);
        }
    }

    /**
     * 清空指定维度+指定类型的所有冷却数据（如清空某维度所有打印冷却）
     */
    public void clearTypeCooldowns(ClientLevel level, String type) {
        if (level == null || type == null) return;
        Map<Identifier, Long2IntOpenHashMap> byDim = this.cooldownMap.get(type);
        if (byDim != null) {
            byDim.remove(level.dimension().identifier());
        }
    }

    /**
     * 清空所有冷却数据（模组重载/退出游戏/全局重置时调用）
     */
    public void clearAllCooldowns() {
        this.cooldownMap.clear();
    }
}
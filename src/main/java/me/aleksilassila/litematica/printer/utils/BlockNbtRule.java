package me.aleksilassila.litematica.printer.utils;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** A block matcher with optional all-of block-state conditions. */
public record BlockNbtRule(String blockMatcher, List<Condition> conditions) {
    private static final String PREFIX = "@nbt:";
    private static final Gson GSON = new Gson();

    public BlockNbtRule {
        blockMatcher = blockMatcher == null ? "" : blockMatcher;
        conditions = List.copyOf((conditions == null ? List.<Condition>of() : conditions).stream()
                .filter(condition -> condition != null && condition.path() != null
                        && condition.path().startsWith("state.") && !condition.path().isBlank())
                .toList());
    }

    public static BlockNbtRule parse(String value) {
        if (value == null || !value.startsWith(PREFIX)) {
            return parseStateSyntax(value, List.of());
        }
        try {
            String json = new String(Base64.getUrlDecoder().decode(value.substring(PREFIX.length())), StandardCharsets.UTF_8);
            Stored stored = GSON.fromJson(json, Stored.class);
            List<Condition> conditions = new ArrayList<>();
            if (stored != null && stored.conditions != null) {
                for (Condition condition : stored.conditions) {
                    if (condition != null && condition.path != null && !condition.path.isBlank()) conditions.add(condition);
                }
            }
            return parseStateSyntax(stored == null ? "" : stored.block, conditions);
        } catch (IllegalArgumentException | JsonSyntaxException ignored) {
            return new BlockNbtRule(value, List.of());
        }
    }

    private static BlockNbtRule parseStateSyntax(String matcher, List<Condition> baseConditions) {
        int start = matcher == null ? -1 : matcher.indexOf('[');
        if (start <= 0) {
            return new BlockNbtRule(matcher, baseConditions);
        }
        int end = matcher.indexOf(']', start + 1);
        if (end < 0) {
            return new BlockNbtRule(matcher, baseConditions);
        }
        String flags = matcher.substring(end + 1).trim();
        if (!flags.isEmpty() && !flags.startsWith(",")) {
            return new BlockNbtRule(matcher, baseConditions);
        }
        List<Condition> conditions = new ArrayList<>(baseConditions);
        String expression = matcher.substring(start + 1, end).trim();
        if (!expression.isEmpty()) {
            for (String term : expression.split(",", -1)) {
                int equal = term.indexOf('=');
                if (equal <= 0 || equal != term.lastIndexOf('=')) {
                    return new BlockNbtRule(matcher, baseConditions);
                }
                String property = term.substring(0, equal).trim();
                String value = term.substring(equal + 1).trim();
                if (property.isEmpty() || value.isEmpty()) {
                    return new BlockNbtRule(matcher, baseConditions);
                }
                conditions.add(new Condition("state." + property, value));
            }
        }
        return new BlockNbtRule(matcher.substring(0, start).trim() + flags, conditions);
    }

    public String encode() {
        if (conditions.isEmpty()) return blockMatcher;
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(
                GSON.toJson(new Stored(blockMatcher, conditions)).getBytes(StandardCharsets.UTF_8));
    }

    public boolean matchesState(BlockState state) {
        for (Condition condition : conditions) {
            if (!condition.path().startsWith("state.")) continue;
            String propertyName = condition.path().substring("state.".length());
            Property<?> property = state.getBlock().getStateDefinition().getProperty(propertyName);
            if (property == null || !matchesPropertyValue(state, property, condition.value())) return false;
        }
        return true;
    }

    private static <T extends Comparable<T>> boolean matchesPropertyValue(BlockState state, Property<T> property, String expected) {
        String actual = property.getName(state.getValue(property));
        return actual.equals(expected == null ? "" : expected.trim());
    }

    public record Condition(String path, String value) { }
    private record Stored(String block, List<Condition> conditions) { }
}

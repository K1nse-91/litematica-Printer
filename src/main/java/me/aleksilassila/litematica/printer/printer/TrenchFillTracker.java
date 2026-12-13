package me.aleksilassila.litematica.printer.printer;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/** Client-thread bookkeeping; independent of game initialization and local placement prediction. */
public final class TrenchFillTracker<P, B> {
    private record Attempt<B>(B block, boolean inside, long deadline) {}
    private Object world;
    private Object scope;
    private final Set<P> required = new LinkedHashSet<>();
    private final Map<P, Attempt<B>> attempts = new HashMap<>();
    private final Map<P, B> plugs = new HashMap<>();

    public void bind(Object world, Object scope) {
        if (this.world != world || !Objects.equals(this.scope, scope)) {
            clear(); this.world = world; this.scope = scope;
        }
    }
    public boolean isWorld(Object world) { return this.world == world; }
    public void clear() { required.clear(); attempts.clear(); plugs.clear(); world = null; scope = null; }
    public void require(P pos) { required.add(pos); }
    public Set<P> requiredPositions() { return Set.copyOf(required); }
    public boolean isRequired(P pos) { return required.contains(pos); }
    public boolean isPending(P pos) { return attempts.containsKey(pos); }
    public boolean hasPending() { return !attempts.isEmpty(); }
    public boolean isPlug(P pos, B block) { return Objects.equals(plugs.get(pos), block) && plugs.containsKey(pos); }
    public void reserve(P pos, B block, boolean inside, long deadline) {
        required.add(pos); attempts.put(pos, new Attempt<>(block, inside, deadline));
    }
    public void cancel(P pos) { attempts.remove(pos); }
    /** Only called for authoritative server block updates, not predicted client blocks. */
    public void confirm(P pos, B block, boolean sealed) {
        if (!isPlug(pos, block)) plugs.remove(pos);
        Attempt<B> attempt = attempts.get(pos);
        if (sealed) {
            if (attempt != null && attempt.inside() && Objects.equals(attempt.block(), block)) plugs.put(pos, block);
            attempts.remove(pos); required.remove(pos);
        } else if (attempt != null) {
            // Rejection or a falling block: retry preparation; never consider the hole finished.
            attempts.remove(pos);
        }
    }

    public void expire(long now, Predicate<P> locallySealed) {
        // Never unlock excavation merely because an unconfirmed optimistic block is visible.
        attempts.entrySet().removeIf(e -> now >= e.getValue().deadline() && !locallySealed.test(e.getKey()));
    }
    public boolean hasTimedOut(long now) {
        return attempts.values().stream().anyMatch(a -> now >= a.deadline());
    }
}

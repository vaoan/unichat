package app.unichat.support;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A map that keeps its newest {@code max} entries and forgets the rest as more come: what was fetched, sent or heard
 * lately, remembered without growing for good. Not thread-safe, as {@link LinkedHashMap}.
 */
public final class BoundedMap<K, V> extends LinkedHashMap<K, V> {
    private static final long serialVersionUID = 1L;
    private final int max;
    /** What is forgotten is handed here, to end what it holds. */
    private final transient Consumer<? super V> dropped;

    private BoundedMap(int max, boolean byUse, Consumer<? super V> dropped) {
        super(16, 0.75f, byUse);
        this.max = max;
        this.dropped = dropped;
    }

    /** Forgets the one used longest ago (read or put). */
    public static <K, V> Map<K, V> byUse(int max) {
        return new BoundedMap<>(max, true, v -> { });
    }

    /** Forgets the one used longest ago, handing it to {@code dropped} (which mustn't touch the map: it's mid-put). */
    public static <K, V> Map<K, V> byUse(int max, Consumer<? super V> dropped) {
        return new BoundedMap<>(max, true, dropped);
    }

    /** Forgets the one put first. */
    public static <K, V> Map<K, V> byAge(int max) {
        return new BoundedMap<>(max, false, v -> { });
    }

    /** A copy that keeps the same bound and order (LinkedHashMap's clone gives this class back, its fields with it). */
    @Override
    @SuppressWarnings("unchecked") // HashMap.clone is Object.clone's copy of this very class
    public BoundedMap<K, V> clone() {
        return (BoundedMap<K, V>) super.clone();
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) { // lesson-ok: bounded-map (the one place)
        if (size() <= max) return false;
        dropped.accept(eldest.getValue());
        return true;
    }
}

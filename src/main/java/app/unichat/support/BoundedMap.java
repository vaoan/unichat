package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A map that keeps its newest {@code max} entries and forgets the rest as more come: what was fetched, sent or heard
 * lately, remembered without growing for good. Not thread-safe, as {@link LinkedHashMap}.
 */
public final class BoundedMap<K, V> extends LinkedHashMap<K, V> {
    private static final long serialVersionUID = 1L;
    private final int max;
    /** Told each value forgotten to make room (what it holds is let go there: a timer, a listener). */
    @SuppressFBWarnings(value = "SE_TRANSIENT_FIELD_NOT_RESTORED", justification = "never serialized: these maps live in memory only; Serializable comes with LinkedHashMap, unused")
    private final transient java.util.function.Consumer<V> forgot;

    private BoundedMap(int max, boolean byUse, java.util.function.Consumer<V> forgot) {
        super(16, 0.75f, byUse);
        this.max = max;
        this.forgot = forgot;
    }

    private BoundedMap(int max, boolean byUse) {
        this(max, byUse, v -> { });
    }

    /** Forgets the one used longest ago (read or put). */
    public static <K, V> Map<K, V> byUse(int max) {
        return new BoundedMap<>(max, true);
    }

    /**
     * The same, {@code forgot} told each value forgotten, as it goes (under the map's lock, if the caller holds one: it
     * should only hand the value on).
     */
    public static <K, V> Map<K, V> byUse(int max, java.util.function.Consumer<V> forgot) {
        return new BoundedMap<>(max, true, forgot);
    }

    /** Forgets the one put first. */
    public static <K, V> Map<K, V> byAge(int max) {
        return new BoundedMap<>(max, false);
    }

    /** A copy that keeps the same bound and order (LinkedHashMap's clone gives this class back, its fields with it). */
    @Override
    @SuppressWarnings("unchecked") // HashMap.clone is Object.clone's copy of this very class
    public BoundedMap<K, V> clone() {
        return (BoundedMap<K, V>) super.clone();
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) { // lesson-ok: bounded-map (the one place)
        boolean full = size() > max;
        if (full) forgot.accept(eldest.getValue());
        return full;
    }
}

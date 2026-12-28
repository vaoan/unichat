package app.unichat.ui.media;

import org.jspecify.annotations.Nullable;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SequencedMap;
import java.util.function.ToLongFunction;

/**
 * Decoded pictures kept by the memory they take, the least recently used going first once {@code budget} is passed;
 * the one just put always stays, whatever its size, until the next. Any thread.
 */
final class PixelLru<V> {
    private final long budget;
    private final ToLongFunction<V> weight;
    private final SequencedMap<String, V> kept = new LinkedHashMap<>(16, 0.75f, true);
    private long bytes;

    PixelLru(long budget, ToLongFunction<V> weight) {
        this.budget = budget;
        this.weight = weight;
    }

    /** What a decoded picture takes in memory: 4 bytes a pixel. */
    static long bytesOf(javafx.scene.image.Image image) {
        return ((long) image.getWidth()) * ((long) image.getHeight()) * 4;
    }

    synchronized @Nullable V get(String key) {
        return kept.get(key);
    }

    /** {@code value} kept under {@code key}, the oldest let go until the rest fits the budget again. */
    synchronized void put(String key, V value) {
        V old = kept.put(key, value);
        if (old != null) bytes -= weight.applyAsLong(old);
        bytes += weight.applyAsLong(value);
        for (Iterator<Map.Entry<String, V>> it = kept.entrySet().iterator(); bytes > budget && it.hasNext(); ) {
            Map.Entry<String, V> e = it.next();
            if (e.getValue() == value) continue;
            bytes -= weight.applyAsLong(e.getValue());
            it.remove();
        }
    }

    synchronized void clear() {
        kept.clear();
        bytes = 0;
    }

    synchronized long bytes() {
        return bytes;
    }

    synchronized int size() {
        return kept.size();
    }
}

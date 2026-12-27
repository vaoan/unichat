package app.unichat.service;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

/**
 * What is told to each key, in the order it was added, by one thread at a time and with no lock held while telling.
 * Whoever {@link #add adds} to a key nobody is telling tells it, and everything added meanwhile after it; the others
 * just leave theirs in the line. So two threads that move one window can't reach it out of order, and a listener that
 * moves the window again is told that after the place it is being told now.
 */
final class InOrder<V> {
    /** A key here is being told by someone; its line is what that one tells next. */
    private final Map<String, ArrayDeque<V>> lines = new HashMap<>();

    /** Puts {@code v} in {@code key}'s line; true when the caller is the one to {@link #tell} it. */
    synchronized boolean add(String key, V v) {
        ArrayDeque<V> line = lines.get(key);
        if (line != null) {
            line.add(v);
            return false;
        }
        line = new ArrayDeque<>();
        line.add(v);
        lines.put(key, line);
        return true;
    }

    /**
     * Tells each of {@code keys}' lines to {@code to} until it's empty. A listener that fails, even with an {@link Error},
     * stops neither the rest of its line nor the other keys' (none is left held with nobody to tell it); the first
     * failure is thrown after, with the others it hid.
     */
    void tell(Iterable<String> keys, BiConsumer<String, V> to) {
        Throwable first = null;
        for (String key : keys) {
            while (true) {
                V next = next(key);
                if (next == null) break;
                try {
                    to.accept(key, next);
                } catch (RuntimeException | Error e) {
                    if (first == null) first = e;
                    else first.addSuppressed(e);
                }
            }
        }
        if (first instanceof RuntimeException r) throw r;
        if (first instanceof Error e) throw e;
    }

    private synchronized @Nullable V next(String key) {
        ArrayDeque<V> line = lines.get(key);
        V next = line == null ? null : line.poll();
        if (next == null) lines.remove(key);
        return next;
    }
}

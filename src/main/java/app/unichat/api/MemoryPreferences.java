package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Preferences kept in memory only: a window without the core, and its tests. */
public final class MemoryPreferences implements Preferences {
    private final Map<String, String> values = new ConcurrentHashMap<>();
    private final List<Consumer<@Nullable String>> listeners = new CopyOnWriteArrayList<>();
    private @Nullable Path dir;

    public MemoryPreferences(Path dir) {
        this.dir = dir;
    }

    /**
     * Its folder this process's own, made the first time it's asked for: only its user can read it (what a window
     * pastes goes there). Never a fixed name in the system's temp folder, which another user could make first or read.
     */
    public MemoryPreferences() {
        this.dir = null;
    }

    @Override public @Nullable String getString(String key) { return values.get(key); }

    @Override public String getString(String key, String def) { return values.getOrDefault(key, def); }

    @Override
    public void set(String key, @Nullable String value) {
        if (value == null) values.remove(key);
        else values.put(key, value);
        for (Consumer<@Nullable String> l : listeners) l.accept(key);
    }

    @Override
    public void clear(String key) {
        if (values.containsKey(key)) set(key, null);
    }

    @Override public void addListener(Consumer<@Nullable String> l) { listeners.add(l); }

    @Override public void removeListener(Consumer<@Nullable String> l) { listeners.remove(l); }

    @Override public void flush() { /* nothing written: it lives in memory */ }

    @Override
    public synchronized Path dir() {
        Path d = dir;
        if (d == null) {
            try {
                d = Files.createTempDirectory("unichat-");
                Path made = d;
                // Gone with the process, with what the core put in it (a photo's copy for sending): deleteOnExit takes only an empty one.
                Runtime.getRuntime().addShutdownHook(new Thread(() -> app.unichat.support.Folders.deleteQuietly(made), "unichat-memory-folder"));
            } catch (IOException e) {
                throw new UncheckedIOException("no folder for the preferences in memory", e);
            }
            dir = d;
        }
        return d;
    }
}

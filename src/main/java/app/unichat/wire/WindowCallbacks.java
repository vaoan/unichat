package app.unichat.wire;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * What each window left with the core: its callbacks by its own ids (two windows both have a "c1"), what each "on…"
 * holds for it, and how to undo each registration. A window that goes, however it goes, is undone whole
 * ({@link #gone}): the core's roles hold nothing of it.
 */
final class WindowCallbacks {
    /** How a window names itself: letters, digits, dashes; anything else is the nameless one. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final Map<String, Object> callbacks = new ConcurrentHashMap<>();
    /** Window and "role.method" to the callback id the "on…" holds ({@link WireMethods#places}). */
    private final Map<String, String> placed = new ConcurrentHashMap<>();
    private final Map<String, Runnable> undo = new ConcurrentHashMap<>();
    /** Each callback's served role: withdrawn, it takes them along ({@link #withdrawn}). */
    private final Map<String, String> owners = new ConcurrentHashMap<>();
    /** At most this many windows' {@link #plays} are kept: a caller can't make the core keep a name per request. */
    private static final int MAX_WINDOWS = 1000;
    /** What each window said it can show. */
    private final Map<String, java.util.Set<String>> plays = new ConcurrentHashMap<>();

    /** The window a request says it comes from, or the nameless one ("" also for a name that isn't one). */
    static String window(@Nullable String said) {
        return said != null && named(said) ? said : "";
    }

    /** Whether {@code name} is one a window may go by. */
    static boolean named(String name) {
        return NAME.matcher(name).matches();
    }

    private static String key(String window, String id) { return window + " " + id; }

    int size() { return callbacks.size(); }

    boolean has(String window, String id) { return callbacks.containsKey(key(window, id)); }

    /** The window's callback {@code id}, made the first time, handed to the served role {@code owner}. */
    Object get(String window, String id, String owner, Supplier<Object> make) {
        owners.put(key(window, id), owner);
        return callbacks.computeIfAbsent(key(window, id), k -> make.get());
    }

    /** Lets {@code id} go: nothing to undo any more. */
    void forget(String window, String id) {
        callbacks.remove(key(window, id));
        undo.remove(key(window, id));
        owners.remove(key(window, id));
    }

    /** How many callbacks the served role {@code owner} holds. */
    int of(String owner) {
        return (int) owners.values().stream().filter(owner::equals).count();
    }

    /** The served role {@code owner} was withdrawn: its callbacks go, with nothing to undo (it is gone). */
    void withdrawn(String owner) {
        for (Map.Entry<String, String> e : java.util.List.copyOf(owners.entrySet())) {
            if (!e.getValue().equals(owner)) continue;
            owners.remove(e.getKey());
            callbacks.remove(e.getKey());
            undo.remove(e.getKey());
        }
    }

    /** Whether the window gave {@code id} to a role that keeps it (an "add…" with its "remove…"), and hasn't taken it back. */
    boolean given(String window, String id) { return undo.containsKey(key(window, id)); }

    /** How to take {@code id} out of the role it was given to, should its window go. */
    void undo(String window, String id, Runnable how) { undo.put(key(window, id), how); }

    /** The callback id the window's "on…" {@code method} holds now is {@code now}: the one before it, if another, goes. */
    void replaced(String window, String method, @Nullable String now) {
        String k = key(window, method);
        String before = now == null ? placed.remove(k) : placed.put(k, now);
        if (before != null && !before.equals(now)) forget(window, before);
    }

    /** Keeps what {@code window} says it can show ({@code "webm,ogg"}); nothing said keeps what it said before. */
    void plays(String window, @Nullable String said) {
        if (said == null || (!plays.containsKey(window) && plays.size() >= MAX_WINDOWS)) return;
        java.util.Set<String> kinds = new java.util.TreeSet<>();
        for (String k : said.split(",", 32)) {
            String kind = k.trim();
            if (NAME.matcher(kind).matches()) kinds.add(kind);
        }
        plays.put(window, java.util.Set.copyOf(kinds));
    }

    /** What {@code window} said it can show; nothing when it said nothing. */
    java.util.Set<String> plays(String window) {
        return plays.getOrDefault(window, java.util.Set.of());
    }

    /** The window went: every registration it left is undone, and it holds nothing here any more. */
    void gone(String window) {
        String prefix = key(window, "");
        // What it holds goes first, then what it registered is undone: whoever hears an undo (the role's remove…) finds
        // the window already let go, never half of it.
        callbacks.keySet().removeIf(k -> k.startsWith(prefix));
        owners.keySet().removeIf(k -> k.startsWith(prefix));
        placed.keySet().removeIf(k -> k.startsWith(prefix));
        plays.remove(window);
        for (String k : java.util.List.copyOf(undo.keySet())) {
            Runnable how = k.startsWith(prefix) ? undo.remove(k) : null;
            if (how == null) continue;
            try {
                how.run();
            } catch (RuntimeException e) {
                System.err.println("Undoing what a window left failed: " + e + (e.getCause() == null ? "" : " (" + e.getCause() + ")"));
            }
        }
    }
}

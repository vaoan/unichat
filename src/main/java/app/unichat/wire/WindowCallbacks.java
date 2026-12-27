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

    /** A window's callback as one served role holds it: the same id given to two roles is two, each its own. */
    record Key(String window, String owner, String id) {}

    /** A registration of a callback: by the "remove…" that takes it back, or by the "on…" that holds it. */
    private record Held(Key key, String by) {}

    /**
     * What is kept while an "add…" is on its way to its role, before its undo is known: claimed, it isn't given twice.
     * Each call's is its own, so a remove (or the window going) meanwhile is seen when the add comes back ({@link #kept}).
     */
    private static final class Claim implements Runnable {
        @Override public void run() {
            // nothing to undo yet: the role hasn't been given it
        }
    }

    private final Map<Key, Object> callbacks = new ConcurrentHashMap<>();
    /** Window and "role.method" to the callback the "on…" holds ({@link WireMethods#places}). */
    private final Map<String, Key> placed = new ConcurrentHashMap<>();
    /** Each registration, and how to undo it should its window go. */
    private final Map<Held, Runnable> undo = new ConcurrentHashMap<>();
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

    int size() { return callbacks.size(); }

    boolean has(Key k) { return callbacks.containsKey(k); }

    /** The window's callback {@code k}, made the first time. */
    Object get(Key k, Supplier<Object> make) {
        return callbacks.computeIfAbsent(k, x -> make.get());
    }

    /**
     * Claims the registration of {@code k} by {@code by} (its "remove…"), as one step: null when it is held already, so
     * the role is never given the same callback twice, however many calls (or at once) give it again. At most
     * {@code max} registrations are held, however few callbacks they hold.
     */
    @Nullable Runnable claim(Key k, String by, int max) {
        if (undo.size() >= max) throw new IllegalStateException("Too many callbacks");
        Runnable mine = new Claim();
        return undo.putIfAbsent(new Held(k, by), mine) == null ? mine : null;
    }

    /**
     * The role was given {@code k} under {@code claim}: from now on {@code how} undoes it. If it was taken back meanwhile
     * (its "remove…" came first, or the window went), the role is undone now, and {@code k} let go.
     */
    void kept(Key k, String by, Runnable claim, Runnable how) {
        if (undo.replace(new Held(k, by), claim, how)) return;
        try {
            how.run();
        } finally {
            forgetIfLoose(k);
        }
    }

    /** The "add…" that made {@code claim} failed: nothing was given. */
    void release(Key k, String by, Runnable claim) {
        undo.remove(new Held(k, by), claim);
        forgetIfLoose(k);
    }

    /** How the window's "on…" holding {@code k} is undone, should its window go. */
    private void undo(Key k, String by, Runnable how) { undo.put(new Held(k, by), how); }

    /** {@code k}'s registration by {@code by} was taken back (its "remove…" was called, or its "add…" failed). */
    void let(Key k, String by) {
        undo.remove(new Held(k, by));
        forgetIfLoose(k);
    }

    /** Lets {@code k} go when nothing registered holds it any more (a job's callback, once the job ended). */
    void forgetIfLoose(Key k) {
        if (undo.keySet().stream().noneMatch(h -> h.key().equals(k))) callbacks.remove(k);
    }

    /** How many callbacks the served role {@code owner} holds. */
    int of(String owner) {
        return (int) callbacks.keySet().stream().filter(k -> k.owner().equals(owner)).count();
    }

    /** The served role {@code owner} was withdrawn: its callbacks go, with nothing to undo (it is gone). */
    void withdrawn(String owner) {
        callbacks.keySet().removeIf(k -> k.owner().equals(owner));
        undo.keySet().removeIf(h -> h.key().owner().equals(owner));
        placed.values().removeIf(k -> k.owner().equals(owner));
    }

    /** The callback the window's "on…" {@code method} of {@code owner} holds now is {@code now}: the one before it, if another, goes. */
    void replaced(String window, String owner, String method, @Nullable Key now, Runnable how) {
        String k = window + " " + owner + " " + method;
        Key before = now == null ? placed.remove(k) : placed.put(k, now);
        if (now != null) undo(now, "on " + method, how);
        if (before != null && !before.equals(now)) let(before, "on " + method);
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
        // What it holds goes first, then what it registered is undone: whoever hears an undo (the role's remove…) finds
        // the window already let go, never half of it.
        callbacks.keySet().removeIf(k -> k.window().equals(window));
        placed.values().removeIf(k -> k.window().equals(window));
        plays.remove(window);
        for (Held h : java.util.List.copyOf(undo.keySet())) {
            Runnable how = h.key().window().equals(window) ? undo.remove(h) : null;
            if (how == null) continue;
            try {
                how.run();
            } catch (RuntimeException e) {
                System.err.println("Undoing what a window left failed: " + e + (e.getCause() == null ? "" : " (" + e.getCause() + ")"));
            }
        }
    }
}

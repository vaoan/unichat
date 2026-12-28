package app.unichat.service;

import app.unichat.api.Notice;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What the core tells the windows that listen, each by its id: a notice, the unread count and the title it makes, a
 * call to come forward at a chat, a call to quit. A window listens through its {@link WindowStates} state
 * ({@code onNotice}, {@code onCount}, …), which keeps whether it's there; here is only who hears what. Each listener is
 * called outside this object's lock.
 */
public final class WindowSignals {
    private final Map<String, Consumer<Notice>> notices = new HashMap<>();
    private final Map<String, Consumer<Integer>> counts = new HashMap<>();
    private final Map<String, Consumer<String>> brings = new HashMap<>();
    private final Map<String, Consumer<String>> titles = new HashMap<>();
    private final Map<String, Runnable> quits = new HashMap<>();
    /** The unread count as told last; -1 before the first. */
    private int count = -1;

    /** Every window's title: Unichat, with the unread count when there is one. */
    public static String title(int unread) {
        return unread > 0 ? I18n.t("window.titleUnread", unread) : I18n.t("window.title");
    }

    /** Tells {@code window} {@code n}; false when it doesn't listen (gone, or never asked). */
    public boolean tellNotice(String window, Notice n) {
        Consumer<Notice> l;
        synchronized (this) {
            l = notices.get(window);
        }
        if (l == null) return false;
        l.accept(n);
        return true;
    }

    /** Tells one window that listens {@code n}: {@code first} if it does, else any; false when none listens. */
    public boolean tellSomeone(Notice n, @Nullable String first) {
        Consumer<Notice> l;
        synchronized (this) {
            l = first == null ? null : notices.get(first);
            if (l == null && !notices.isEmpty()) l = notices.values().iterator().next();
        }
        if (l == null) return false;
        l.accept(n);
        return true;
    }

    /** Tells every window that listens {@code n} (a chat read: its notices go everywhere). */
    public void tellEveryone(Notice n) {
        List<Consumer<Notice>> all;
        synchronized (this) {
            all = List.copyOf(notices.values());
        }
        all.forEach(l -> l.accept(n));
    }

    /** Asks {@code window} to come forward at {@code chatId} ("" for where it is); false when it doesn't listen. */
    public boolean tellBring(String window, String chatId) {
        Consumer<String> l;
        synchronized (this) {
            l = brings.get(window);
        }
        if (l == null) return false;
        l.accept(chatId);
        return true;
    }

    /** Asks {@code window} to quit the whole Unichat once its own work is done; false when it doesn't listen. */
    public boolean tellQuit(String window) {
        Runnable l;
        synchronized (this) {
            l = quits.get(window);
        }
        if (l == null) return false;
        l.run();
        return true;
    }

    /** The unread count changed: every window that listens hears it, and one that listens later hears it first. */
    public void tellCount(int unread) {
        List<Consumer<Integer>> all;
        List<Consumer<String>> titled;
        synchronized (this) {
            count = unread;
            all = List.copyOf(counts.values());
            titled = List.copyOf(titles.values());
        }
        all.forEach(l -> l.accept(unread));
        String t = title(unread);
        titled.forEach(l -> l.accept(t));
    }

    synchronized void onNotice(String window, @Nullable Consumer<Notice> l) { put(notices, window, l); }

    synchronized void onBring(String window, @Nullable Consumer<String> l) { put(brings, window, l); }

    synchronized void onQuit(String window, @Nullable Runnable l) { put(quits, window, l); }

    /** {@code window} hears the title from now on; the count told last, -1 before the first. */
    synchronized int onTitle(String window, @Nullable Consumer<String> l) {
        put(titles, window, l);
        return count;
    }

    /** {@code window} hears the count from now on; the count told last, -1 before the first. */
    synchronized int onCount(String window, @Nullable Consumer<Integer> l) {
        put(counts, window, l);
        return count;
    }

    /** {@code window} went: it hears nothing more. */
    synchronized void forget(String window) {
        for (Map<String, ?> m : List.of(notices, counts, brings, titles, quits)) m.remove(window);
    }

    /** The windows that listen to something here. */
    synchronized Set<String> listening() {
        Set<String> out = new HashSet<>();
        for (Map<String, ?> m : List.of(notices, counts, brings, titles, quits)) out.addAll(m.keySet());
        return out;
    }

    private static <T> void put(Map<String, T> to, String window, @Nullable T l) {
        if (l == null) to.remove(window);
        else to.put(window, l);
    }
}

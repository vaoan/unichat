package app.unichat.service;

import app.unichat.api.Notice;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.settings.Settings;
import app.unichat.support.BackgroundWriter;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Every window's {@link WindowState}, by its id, and every chat's draft: {@code windows.json} in the data folder (the
 * owner's only: drafts are what the person wrote), saved in the background. A window gone keeps its place for when it
 * comes back; a chat gone takes its draft and its place in every window with it.
 */
public final class WindowStates {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** How many windows' places are kept: every tab ever opened is a window of its own; the latest ones are kept. */
    static final int PLACES_KEPT = 100;
    /** How many chats' reading places are kept: the ones read latest. */
    static final int SCROLLS_KEPT = 1000;
    private static @Nullable WindowStates shared;

    /** Null in memory only ({@link #inMemory}): nothing is read or written. */
    private final @Nullable Path file;
    /** In the order last used, the oldest first: past {@link #PLACES_KEPT}, the one used longest ago goes. */
    private final Map<String, Place> places = app.unichat.support.BoundedMap.byAge(PLACES_KEPT); // a move puts it back last
    private final Map<String, String> drafts = new LinkedHashMap<>();
    /** Where each chat was being read (a message's id), by chat; a chat at its newest has none. */
    private final Map<String, String> scrolls = app.unichat.support.BoundedMap.byAge(SCROLLS_KEPT); // a move puts it back last
    private final Map<String, Consumer<Place>> listeners = new HashMap<>();
    private final Map<String, Boolean> notifies = new HashMap<>();
    private final Map<String, Consumer<Notice>> noticeListeners = new HashMap<>();
    private final Map<String, Consumer<Integer>> countListeners = new HashMap<>();
    private final Map<String, Consumer<String>> bringListeners = new HashMap<>();
    private final Map<String, Consumer<String>> titleListeners = new HashMap<>();
    private final Map<String, Runnable> quitListeners = new HashMap<>();
    /** The windows that said they're hidden (minimised): there, but nobody sees them. */
    private final Set<String> hidden = new HashSet<>();
    /** Hear whether some window is there and shown, and focused, as it changes; and what they heard last. */
    private final List<Consumer<Presence>> presenceListeners = new java.util.ArrayList<>();
    private Presence presenceTold = new Presence(false, false);
    /** The windows that have the focus now (each says so; a computer gives it to one, a test may give it to two). */
    private final Set<String> focusedNow = new HashSet<>();
    private @Nullable String focusedLast;
    /** The unread count as told last; -1 before the first. */
    private int count = -1;
    private final BackgroundWriter writer;

    /** Each list's name: the one the Java window's list shows over it. */
    private static String title(View v) {
        return app.unichat.support.I18n.t(switch (v) {
            case INBOX -> "chatList.title.inbox";
            case UNREAD -> "chatList.title.unread";
            case FAVORITES -> "chatList.title.favorites";
            case LOW_PRIORITY -> "chatList.title.lowPriority";
            case ARCHIVED -> "chatList.title.archived";
            case FOLDERS -> "chatList.title.folders";
        });
    }

    public WindowStates(Path file) {
        this.file = file;
        this.writer = new BackgroundWriter("window-states", this, this::save);
        try {
            if (Files.isRegularFile(file)) read(JSON.readTree(file.toFile()));
        } catch (IOException | RuntimeException e) {
            System.err.println("Window states not read (" + e.getClass().getSimpleName() + "): starting with none");
            places.clear();
            drafts.clear();
            scrolls.clear();
        }
    }

    private WindowStates() {
        this.file = null;
        this.writer = new BackgroundWriter("window-states", this, this::save);
    }

    /** Kept in memory only, never read from nor written to a file: a window of a test's own. */
    public static WindowStates inMemory() {
        return new WindowStates();
    }

    /** The core's, in its data folder. */
    public static synchronized WindowStates shared() {
        WindowStates s = shared;
        if (s == null) {
            s = new WindowStates(Settings.dataDir().resolve("windows.json"));
            shared = s;
        }
        return s;
    }

    /** Waits for the core's places to be written, if it ever had any (quitting: the writer's thread doesn't outlive it). */
    public static void flushShared() {
        WindowStates s;
        synchronized (WindowStates.class) {
            s = shared;
        }
        if (s != null) s.flush();
    }

    /** {@code window}'s state. */
    public WindowState of(String window) {
        return new Of(window);
    }

    /** The window that had the focus last, or null. */
    public synchronized @Nullable String focusedLast() { return focusedLast; }

    /** Whether {@code window} said it can show notices. */
    public synchronized boolean canNotify(String window) { return notifies.getOrDefault(window, false); }

    /** {@code window} went (its events ended): its place stays for when it's back, nobody hears it meanwhile. */
    public synchronized void gone(String window) {
        listeners.remove(window);
        notifies.remove(window);
        noticeListeners.remove(window);
        countListeners.remove(window);
        bringListeners.remove(window);
        titleListeners.remove(window);
        quitListeners.remove(window);
        focusedNow.remove(window);
        hidden.remove(window);
        if (window.equals(focusedLast)) focusedLast = null;
        shownChanged();
    }

    /** Whether some window is there and shown (not said hidden), and whether one of them has the focus. */
    public record Presence(boolean shown, boolean focused) {}

    /**
     * {@code l} hears whether some window is there (it listens to the core: its events are open) and hasn't said it's
     * hidden, and whether one has the focus: now, then as it changes. Called under this object's lock, so it only hands
     * the value on.
     */
    public synchronized void addPresenceListener(Consumer<Presence> l) {
        presenceListeners.add(l);
        presenceTold = presence();
        l.accept(presenceTold);
    }

    private Presence presence() {
        Set<String> there = new HashSet<>();
        for (Map<String, ?> m : List.of(listeners, noticeListeners, countListeners, bringListeners, titleListeners, quitListeners)) {
            there.addAll(m.keySet());
        }
        there.removeAll(hidden);
        Set<String> focused = new HashSet<>(focusedNow);
        focused.retainAll(there);
        return new Presence(!there.isEmpty(), !focused.isEmpty());
    }

    /** Tells the listeners when the windows' presence changed. Under the lock. */
    private void shownChanged() {
        Presence now = presence();
        if (now.equals(presenceTold)) return;
        presenceTold = now;
        for (Consumer<Presence> l : presenceListeners) l.accept(now);
    }

    /** {@code chatId} is no more: its draft goes, and every window that had it open has none. */
    public void chatGone(String chatId) {
        Map<String, Place> moved = new HashMap<>();
        synchronized (this) {
            drafts.remove(chatId);
            scrolls.remove(chatId);
            for (Map.Entry<String, Place> e : places.entrySet()) {
                Place p = e.getValue();
                if (chatId.equals(p.chatId())) {
                    Place now = new Place(p.view(), p.search(), null, p.sideTab());
                    e.setValue(now);
                    moved.put(e.getKey(), now);
                }
            }
        }
        writer.request();
        moved.forEach(this::tell);
    }

    /** Whether a window that has the focus now shows {@code chatId}: the person is reading it. */
    public synchronized boolean viewing(String chatId) {
        for (String w : focusedNow) {
            Place p = places.get(w);
            if (p != null && chatId.equals(p.chatId())) return true;
        }
        return false;
    }

    /** Tells {@code window} {@code n}; false when it doesn't listen (gone, or never asked). */
    public boolean tellNotice(String window, Notice n) {
        Consumer<Notice> l;
        synchronized (this) {
            l = noticeListeners.get(window);
        }
        if (l == null) return false;
        l.accept(n);
        return true;
    }

    /** Asks {@code window} to come forward at {@code chatId} ("" for where it is); false when it doesn't listen. */
    public boolean tellBring(String window, String chatId) {
        Consumer<String> l;
        synchronized (this) {
            l = bringListeners.get(window);
        }
        if (l == null) return false;
        l.accept(chatId);
        return true;
    }

    /** Tells one window that listens {@code n}: {@code first} if it does, else any; false when none listens. */
    public boolean tellSomeone(Notice n, @Nullable String first) {
        Consumer<Notice> l;
        synchronized (this) {
            l = first == null ? null : noticeListeners.get(first);
            if (l == null && !noticeListeners.isEmpty()) l = noticeListeners.values().iterator().next();
        }
        if (l == null) return false;
        l.accept(n);
        return true;
    }

    /** Asks {@code window} to quit the whole Unichat once its own work is done; false when it doesn't listen. */
    public boolean tellQuit(String window) {
        Runnable l;
        synchronized (this) {
            l = quitListeners.get(window);
        }
        if (l == null) return false;
        l.run();
        return true;
    }

    /** Tells every window that listens {@code n} (a chat read: its notices go everywhere). */
    public void tellEveryone(Notice n) {
        List<Consumer<Notice>> all;
        synchronized (this) {
            all = List.copyOf(noticeListeners.values());
        }
        all.forEach(l -> l.accept(n));
    }

    /** The unread count changed: every window that listens hears it, and one that listens later hears it first. */
    public void tellCount(int unread) {
        List<Consumer<Integer>> all;
        List<Consumer<String>> titled;
        synchronized (this) {
            count = unread;
            all = List.copyOf(countListeners.values());
            titled = List.copyOf(titleListeners.values());
        }
        all.forEach(l -> l.accept(unread));
        String t = title(unread);
        titled.forEach(l -> l.accept(t));
    }

    /** Every window's title: Unichat, with the unread count when there is one. */
    public static String title(int unread) {
        return unread > 0 ? app.unichat.support.I18n.t("window.titleUnread", unread) : app.unichat.support.I18n.t("window.title");
    }

    /** Waits for what was changed to be written. */
    public void flush() { writer.flush(); }

    private void tell(String window, Place place) {
        Consumer<Place> l;
        synchronized (this) {
            l = listeners.get(window);
        }
        if (l != null) l.accept(place);
    }

    private final class Of implements WindowState {
        private final String window;

        Of(String window) {
            this.window = window;
        }

        @Override
        public Place place() {
            synchronized (WindowStates.this) {
                return places.getOrDefault(window, Place.START);
            }
        }

        private void move(java.util.function.UnaryOperator<Place> change) {
            Place now;
            synchronized (WindowStates.this) {
                Place before = places.getOrDefault(window, Place.START);
                now = change.apply(before);
                if (now.equals(before)) return;
                places.remove(window); // put back last: the latest used
                places.put(window, now);
            }
            writer.request();
            tell(window, now);
        }

        @Override
        public List<Named> views() {
            return java.util.Arrays.stream(View.values()).map(v -> new Named(v, title(v))).toList();
        }

        @Override public void show(View view) { move(p -> new Place(view, p.search(), p.chatId(), p.sideTab())); }

        @Override public void search(String text) { move(p -> new Place(p.view(), text, p.chatId(), p.sideTab())); }

        @Override public void open(@Nullable String chatId) { move(p -> new Place(p.view(), p.search(), chatId, p.sideTab())); }

        @Override public void sideTab(String tab) { move(p -> new Place(p.view(), p.search(), p.chatId(), tab)); }

        @Override
        public String draft(String chatId) {
            synchronized (WindowStates.this) {
                return drafts.getOrDefault(chatId, "");
            }
        }

        @Override
        public void setDraft(String chatId, String text) {
            synchronized (WindowStates.this) {
                if (text.equals(drafts.getOrDefault(chatId, ""))) return;
                if (text.isEmpty()) drafts.remove(chatId);
                else drafts.put(chatId, text);
            }
            writer.request();
        }

        @Override
        public void scrolledTo(String chatId, String messageId) {
            synchronized (WindowStates.this) {
                if (messageId.equals(scrolls.getOrDefault(chatId, ""))) return;
                scrolls.remove(chatId); // put back last: the latest read
                if (!messageId.isEmpty()) scrolls.put(chatId, messageId);
            }
            writer.request();
        }

        @Override
        public String scrolled(String chatId) {
            synchronized (WindowStates.this) {
                return scrolls.getOrDefault(chatId, "");
            }
        }

        @Override
        public void focus(boolean focused) {
            synchronized (WindowStates.this) {
                if (focused) {
                    focusedLast = window;
                    WindowStates.this.focusedNow.add(window);
                } else {
                    WindowStates.this.focusedNow.remove(window);
                }
                shownChanged();
            }
        }

        @Override
        public void shown(boolean shown) {
            synchronized (WindowStates.this) {
                if (shown) hidden.remove(window);
                else hidden.add(window);
                shownChanged();
            }
        }

        @Override
        public void canNotify(boolean can) {
            synchronized (WindowStates.this) {
                notifies.put(window, can);
            }
        }

        @Override
        public void onPlace(@Nullable Consumer<Place> listener) {
            synchronized (WindowStates.this) {
                if (listener == null) listeners.remove(window);
                else listeners.put(window, listener);
                shownChanged();
            }
        }

        @Override
        public void onNotice(@Nullable Consumer<Notice> listener) {
            synchronized (WindowStates.this) {
                if (listener == null) noticeListeners.remove(window);
                else noticeListeners.put(window, listener);
                shownChanged();
            }
        }

        @Override
        public void onTitle(@Nullable Consumer<String> listener) {
            int now;
            synchronized (WindowStates.this) {
                if (listener == null) {
                    titleListeners.remove(window);
                    shownChanged();
                    return;
                }
                titleListeners.put(window, listener);
                shownChanged();
                now = count;
            }
            listener.accept(title(Math.max(0, now)));
        }

        @Override
        public void onBring(@Nullable Consumer<String> listener) {
            synchronized (WindowStates.this) {
                if (listener == null) bringListeners.remove(window);
                else bringListeners.put(window, listener);
                shownChanged();
            }
        }

        @Override
        public void onQuit(@Nullable Runnable listener) {
            synchronized (WindowStates.this) {
                if (listener == null) quitListeners.remove(window);
                else quitListeners.put(window, listener);
                shownChanged();
            }
        }

        @Override
        public void onCount(@Nullable Consumer<Integer> listener) {
            int now;
            synchronized (WindowStates.this) {
                if (listener == null) {
                    countListeners.remove(window);
                    shownChanged();
                    return;
                }
                countListeners.put(window, listener);
                shownChanged();
                now = count;
            }
            if (now >= 0) listener.accept(now);
        }
    }

    private void read(JsonNode root) {
        root.path("places").properties().forEach(e -> {
            JsonNode p = e.getValue();
            View view;
            try {
                view = View.valueOf(p.path("view").asText(View.INBOX.name()));
            } catch (IllegalArgumentException unknown) {
                view = View.INBOX;
            }
            places.put(e.getKey(), new Place(view, p.path("search").asText(""), p.path("chatId").isTextual() ? p.get("chatId").asText() : null,
                    p.path("sideTab").asText("")));
        });
        root.path("drafts").properties().forEach(e -> {
            if (e.getValue().isTextual() && !e.getValue().asText().isEmpty()) drafts.put(e.getKey(), e.getValue().asText());
        });
        root.path("scrolls").properties().forEach(e -> {
            if (e.getValue().isTextual() && !e.getValue().asText().isEmpty()) scrolls.put(e.getKey(), e.getValue().asText());
        });
    }

    private void save() {
        Path to = file;
        if (to == null) return; // in memory only
        ObjectNode root = JSON.createObjectNode();
        synchronized (this) {
            ObjectNode p = root.putObject("places");
            places.forEach((w, place) -> p.putObject(w).put("view", place.view().name()).put("search", place.search())
                    .put("chatId", place.chatId()).put("sideTab", place.sideTab()));
            ObjectNode d = root.putObject("drafts");
            drafts.forEach(d::put);
            ObjectNode r = root.putObject("scrolls");
            scrolls.forEach(r::put);
        }
        try {
            SafeFile.at(to).ownerOnly().write(JSON.writeValueAsBytes(root));
        } catch (IOException e) {
            System.err.println("Window states not saved: " + e.getMessage());
        }
    }
}

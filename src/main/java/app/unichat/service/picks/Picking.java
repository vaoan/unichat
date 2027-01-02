package app.unichat.service.picks;

import app.unichat.api.Core;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.service.FavoriteRefresh;
import app.unichat.service.Toasts;
import app.unichat.support.BoundedMap;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;

/**
 * A session's picks, one per window: the media library and the sticker sets they share, and rebuilding the favourite
 * stickers (by itself once Telegram is connected, again only after 10 minutes when a set failed). Each window's GIF
 * search and what it's told are its own ({@link WindowPicks}).
 */
public final class Picking {
    /** As many windows' picks as places are kept. */
    static final int KEPT = 100;
    /** A rebuild a set failed in tries again by itself only after this. */
    static final long RETRY_MS = 10 * 60_000;

    private final ChatService svc;
    private final Later later;
    private final Clock clock;
    private final Toasts toasts;
    private final Executor work;
    private final BiFunction<String, String, @Nullable String> takeReply;
    private final java.util.function.BiPredicate<String, String> editing;
    private volatile MediaLibrary library;
    /** What the sets' failures are timed by (a test moves it). */
    private volatile java.util.function.LongSupplier now;
    private final StickerShelf shelf;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /**
     * What hears the library, holding these picks weakly: the library is the data folder's, kept for the run by
     * {@link Libraries}, and held every session that ever picked (and its service) while listening to it.
     */
    private volatile Runnable libraryHeard;
    /** The preferences heard for what the picks answer after one changes: the core's, they outlive the session. */
    private final app.unichat.api.Preferences prefs = Core.preferences();
    /** Whether stickers are suggested, as last heard: when it changes, what every window's box offers does too. */
    private final java.util.concurrent.atomic.AtomicBoolean suggesting = new java.util.concurrent.atomic.AtomicBoolean(prefs.suggestStickers());
    /** What hears {@link #prefs}, holding these picks weakly (lesson weak-shared-listener). */
    private final java.util.function.Consumer<@Nullable String> prefsHeard =
            app.unichat.support.WeakListener.one(this, (p, key) -> p.preferenceChanged(), prefs::removeListener);
    private final Map<String, WindowPicks> windows = BoundedMap.byUse(KEPT, this::forgot); // guarded by itself
    /** The windows served in-process ({@link #hold}): never let go for room. Guarded by {@link #windows}. */
    private final Map<String, WindowPicks> held = new java.util.HashMap<>();
    /** Windows' picks let go for room: they hear nothing more once out of the lock. Guarded by {@link #windows}. */
    private final List<WindowPicks> forgotten = new ArrayList<>();
    private volatile boolean stopped;
    /** Guarded by this. */
    private boolean rebuilding;
    private long notBefore;

    /**
     * {@code takeReply}: what the window's box answers in a chat, taken (window, chat); {@code editing}: whether the
     * window's box edits in a chat; {@code work}: where blocking calls run (a provider's search, a download).
     */
    public Picking(ChatService svc, Later later, Clock clock, Toasts toasts, Executor work,
                   BiFunction<String, String, @Nullable String> takeReply, java.util.function.BiPredicate<String, String> editing) {
        this.svc = svc;
        this.later = later;
        this.clock = clock;
        this.toasts = toasts;
        this.work = work;
        this.takeReply = takeReply;
        this.editing = editing;
        this.library = Libraries.at(Core.preferences().dir().resolve("media-library.json"));
        this.now = clock::millis;
        this.shelf = new StickerShelf(svc, () -> now.getAsLong(), this::tell); // NOPMD: LambdaCanBeMethodReference, now is read at each ask (useClock changes it)
        this.libraryHeard = hear(library);
        svc.addListener(packs);
        prefs.addListener(prefsHeard);
        if (svc instanceof app.unichat.service.KeptCopies k) k.addCopiesListener(copiesCame);
        KeptMedia.keepCached(svc, library);
    }

    /** {@code lib} heard for these picks, held weakly: once they're gone, the next change takes the listener away. */
    private Runnable hear(MediaLibrary lib) {
        Runnable heard = app.unichat.support.WeakListener.of(this, Picking::libraryChanged, lib::removeListener);
        lib.addListener(heard);
        return heard;
    }

    /**
     * A preference changed: turning sticker suggestions off or on changes what every window's box offers, so each is told
     * (its row showing goes or comes); any other tells nothing.
     */
    private void preferenceChanged() {
        boolean on = prefs.suggestStickers();
        if (suggesting.getAndSet(on) != on) tell();
    }

    /** The library changed: what the cache keeps follows, and every window is told. */
    private void libraryChanged() {
        KeptMedia.keepCached(svc, library);
        tell();
    }

    /** Favourites got their copy: each one's tile is another now ({@code MediaTabs}), so every window draws it again. */
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeCopiesListener takes away what addCopiesListener added
    private final Runnable copiesCame = this::tell;

    /** Hears the core say a set changed. */
    private final ChatService.Listener packs = new ChatService.Listener() {
        @Override public void stickerPackChanged(String url) { packChanged(url); }

        @Override public void accountsChanged() { rebuildOnce(telegram()); }
    };

    /** Whether a Telegram account is connected now. */
    private boolean telegram() {
        return svc.accounts().stream().anyMatch(a -> a.network() == app.unichat.model.Network.TELEGRAM
                && a.status() == app.unichat.model.AccountStatus.CONNECTED);
    }

    /** Tests: the library is {@code other} from now (a file of the test's own), heard in place of the one before. */
    public void useLibrary(MediaLibrary other) {
        library.removeListener(libraryHeard);
        library = other;
        libraryHeard = hear(other);
        tell();
    }

    /** Tests: the sets' failures are timed by {@code millis} from now. */
    public void useClock(java.util.function.LongSupplier millis) {
        now = millis;
    }

    /** {@code window}'s picks: the same each time while it's kept. */
    public Picks picks(String window) {
        if (stopped) return made(window);
        WindowPicks w;
        List<WindowPicks> gone;
        synchronized (windows) {
            WindowPicks h = held.get(window);
            w = h != null ? h : windows.computeIfAbsent(window, this::made);
            gone = List.copyOf(forgotten);
            forgotten.clear();
        }
        gone.forEach(g -> g.onChanged(null)); // let go for room: its listener with it
        return w;
    }

    /** {@code window} is served in-process and keeps its picks: never let go for room, until it goes. */
    public void hold(String window) {
        synchronized (windows) {
            if (stopped || held.containsKey(window)) return;
            WindowPicks w = windows.remove(window);
            held.put(window, w != null ? w : made(window));
        }
    }

    private void forgot(WindowPicks w) {
        forgotten.add(w);
    }

    private WindowPicks made(String window) {
        return new WindowPicks(this, window);
    }

    /** {@code window} went: it's told nothing more. */
    public void gone(String window) {
        WindowPicks w;
        synchronized (windows) {
            w = held.remove(window);
            if (w == null) w = windows.remove(window);
        }
        if (w != null) w.onChanged(null);
    }

    /** The core says {@code url}'s set changed ({@code ChatService.Listener.stickerPackChanged}). */
    public void packChanged(String url) {
        shelf.changed(url);
    }

    /** The session ended: no window is told anything more. */
    public void stop() {
        stopped = true;
        library.removeListener(libraryHeard);
        svc.removeListener(packs);
        prefs.removeListener(prefsHeard);
        if (svc instanceof app.unichat.service.KeptCopies k) k.removeCopiesListener(copiesCame);
        List<WindowPicks> all;
        synchronized (windows) {
            all = new ArrayList<>(windows.values());
            all.addAll(held.values());
            windows.clear();
            held.clear();
        }
        all.forEach(w -> w.onChanged(null));
        listeners.clear();
    }

    /**
     * Once on this computer, when Telegram is connected: the favourites saved before Unichat got Telegram's stickers as
     * they are are rebuilt from their sets. Done for good only when every set could be brought.
     */
    public void rebuildOnce(boolean telegramConnected) {
        if (!telegramConnected || Core.preferences().favoritesRebuilt()) return;
        synchronized (this) {
            if (clock.millis() < notBefore) return;
        }
        rebuild(null);
    }

    /** Rebuilds the favourite stickers; {@code window} asked for it (null: by itself, saying only what changed). */
    void rebuild(@Nullable String window) {
        synchronized (this) {
            if (rebuilding) return;
            rebuilding = true;
        }
        if (window != null) toasts.tell(window, I18n.t("library.rebuilding"));
        var _ = FavoriteRefresh.run(svc, library).whenComplete((r, err) -> {
            synchronized (this) {
                rebuilding = false;
                if (r == null || r.failedSets() > 0) notBefore = clock.millis() + RETRY_MS;
            }
            if (r == null) {
                if (err != null) System.err.println("Favourite stickers not rebuilt: " + err);
                if (window != null) toasts.tell(window, I18n.t("library.rebuildFailed"));
                return;
            }
            if (r.failedSets() == 0) Core.preferences().setFavoritesRebuilt(true);
            if (window != null) toasts.tell(window, I18n.n("library.rebuilt", r.rebuilt()));
            else if (r.rebuilt() > 0) toasts.tellAll(I18n.n("library.rebuilt", r.rebuilt()));
        });
    }

    private void tell() {
        for (Runnable l : listeners) l.run();
    }

    void addListener(Runnable l) { listeners.add(l); }

    void removeListener(Runnable l) { listeners.remove(l); }

    ChatService svc() { return svc; }

    Later later() { return later; }

    Clock clock() { return clock; }

    Toasts toasts() { return toasts; }

    Executor work() { return work; }

    MediaLibrary library() { return library; }

    StickerShelf shelf() { return shelf; }

    @Nullable String takeReply(String window, String chatId) { return takeReply.apply(window, chatId); }

    boolean editing(String window, String chatId) { return editing.test(window, chatId); }
}

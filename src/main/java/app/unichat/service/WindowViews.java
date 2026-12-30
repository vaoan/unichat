package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.BridgeReleases;
import app.unichat.api.ChatList;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.SignIns;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.service.pages.Book;
import app.unichat.service.pages.Steps;
import app.unichat.support.Later;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A session's roles that are each window's own ({@link WindowRoles}), one set per service: every window, the Java one and
 * the web's, gets its place, its bars, its chat list, its settings and its look from here, so each draws what the core decides. The session holds it (its
 * preferences' failures go to every window), and so does each window's role; it never holds the session alive.
 */
public final class WindowViews {
    /** The core's clock: the computer's time, in its zone; every time the core says is said in it (the tray's too). */
    public static final Clock CLOCK = Clock.system(ZoneId.systemDefault());
    private static final Map<ChatService, WeakReference<WindowViews>> BY_SERVICE = new WeakHashMap<>();
    /**
     * The services whose views were let go (their session ended) and not started again: asked again (a page's call on its
     * way as the session signs out), they get views already stopped, which follow and start nothing, never live ones.
     */
    private static final Map<ChatService, WeakReference<WindowViews>> ENDED = new WeakHashMap<>();

    private final ChatService svc;
    private final WindowStates states;
    private final Later later;
    private final Clock clock;
    private final Storage disk;
    private final Supplier<AppUpdates> updates;
    private final Toasts toasts;
    private final BarChanges changes;
    private final ListChanges listChanges;
    /** The cloud heard for the rail's gear while a list listens. */
    private final GearFollower<CloudSync> gear;
    private final SpaceOffers offers;
    private final SpaceTrees trees = new SpaceTrees();
    private final ChatOpening opening;
    private final SpaceJoins joins;
    private final Executor work;
    private final SignInWindows signIns;
    /** The windows' open chats: older history, pins shown, who hears them. */
    private final OpenChats openChats;
    private final SnapshotDemos demos;
    /** What each window is picking in its chat. */
    private final Pickings pickings = new Pickings();
    /** Each window's message box. */
    private final app.unichat.service.compose.Composing composing;
    private final SettingsChanges settingsChanges;
    /** The look's changes, told apart from the settings' (each window has one listener of each). */
    private final SettingsChanges lookChanges;
    private volatile Book book = Book.standard();
    private volatile boolean stopped;
    private final Map<String, Steps> steps = new ConcurrentHashMap<>();
    private volatile @Nullable Session session;
    /** The windows showing a page that draws the cloud as it goes; the cloud is heard only while there's one. */
    private final Set<String> onCloudPages = ConcurrentHashMap.newKeySet();
    private @Nullable CloudSync cloudFollowed; // guarded by this
    /** One instance: removeListener takes away what addListener added. */
    private final Runnable onCloud;
    /** The settings page each window shows while its sheet is Settings: moving off it or going leaves that page. */
    private final Map<String, String> settingsShown = new ConcurrentHashMap<>();
    /** What hears the shared places for these views, holding them weakly: the places outlive every session. */
    private final Heard heard;
    /**
     * Each window's new chat, guarded by itself: as many as the places kept (a window id used once and never again, made
     * up or a tab gone without its events ending, is let go: its contacts and timers ended), the one used longest ago going.
     */
    private final Map<String, NewChats> newChats = new java.util.LinkedHashMap<>(16, 0.75f, true); // by use: the eldest is the one used longest ago
    /** The windows held ({@link #hold}): their parts are never let go for room. */
    private final Set<String> held = ConcurrentHashMap.newKeySet();

    private WindowViews(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk, Supplier<AppUpdates> updates,
                        Executor work) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.clock = clock;
        this.disk = disk;
        this.updates = updates;
        this.toasts = new Toasts(svc::preferencesWarning);
        this.changes = new BarChanges(svc, disk, updates, new Tasks.Sources(() -> UploadQueue.of(svc), () -> Savings.of(svc), svc,
                Core::protection, svc::olderChats, svc), later, clock, this::cloud);
        this.gear = new GearFollower<>(this::cloud, CloudSync::addListener, CloudSync::removeListener, this::railMoved);
        this.listChanges = new ListChanges(svc, states, later, List.of(new Reading(svc, states), new ArchiveOpen(svc, states, later),
                new OpenChatGone(svc, states), gear,
                new GearFollower<>(Core::bridgeReleases, BridgeReleases::addListener, BridgeReleases::removeListener, this::bridgesMoved)));
        this.offers = new SpaceOffers(svc, later, toasts, listChanges::soon, listChanges::listened);
        this.opening = new ChatOpening(this);
        this.joins = new SpaceJoins(this);
        this.settingsChanges = new SettingsChanges(later, svc);
        this.onCloud = settingsChanges::tell;
        this.lookChanges = new SettingsChanges(later);
        this.heard = new Heard(this, states);
        this.work = work;
        this.signIns = new SignInWindows(this);
        this.openChats = new OpenChats(svc, PinnedMessages.get(), toasts::tell, this::cloud);
        this.demos = new SnapshotDemos(svc, openChats);
        this.composing = new app.unichat.service.compose.Composing(svc, later, clock, toasts, work, states::of);
    }

    /**
     * The places, windows gone and drafts from another computer (into the box showing its chat), heard for views it holds weakly (the shared places would otherwise keep every
     * session's views, and its service, for good): once they're let go, it takes itself away.
     */
    private static final class Heard implements BiConsumer<String, Place>, Consumer<String>, WindowStates.DraftCame {
        private final WeakReference<WindowViews> views;
        private final WindowStates states;

        Heard(WindowViews views, WindowStates states) {
            this.views = new WeakReference<>(views);
            this.states = states;
        }

        @Override
        public void accept(String window, Place place) {
            WindowViews v = views.get();
            if (v == null) unhear();
            else v.moved(window, place);
        }

        @Override
        public void accept(String window) {
            WindowViews v = views.get();
            if (v == null) unhear();
            else v.gone(window);
        }

        @Override
        public void came(String chatId, String was, String now) {
            WindowViews v = views.get();
            if (v == null) unhear();
            else v.composing.draftCame(chatId, was, now);
        }

        void hear() {
            states.addPlaceListener(this);
            states.addGoneListener(this);
            states.onDraftCame(this);
        }

        void unhear() {
            states.removePlaceListener(this);
            states.removeGoneListener(this);
            states.removeDraftCame(this);
        }
    }

    /** {@code svc}'s, made the first time it's asked: every window's place in {@link WindowStates#shared}, the real clock in this computer's zone. */
    public static synchronized WindowViews of(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views != null) return views;
        return ENDED.containsKey(svc) ? ended(svc) : start(svc, WindowStates.shared(), Later.REAL, CLOCK);
    }

    /** Views for {@code svc}, whose session ended: stopped from the start, their places in memory, kept while used. */
    private static WindowViews ended(ChatService svc) {
        WeakReference<WindowViews> kept = ENDED.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views != null) return views;
        WindowViews made = new WindowViews(svc, WindowStates.inMemory(), Later.REAL, CLOCK, Storage.SHARED,
                Core::updates, Runnable::run);
        made.stopAll();
        ENDED.put(svc, new WeakReference<>(made));
        return made;
    }

    /**
     * {@code svc}'s views, started with their places kept only in memory if it has none yet: a window of a test's own,
     * whose place and drafts no other test reads (the core's file is shared by every service of a run).
     */
    public static synchronized WindowViews ofItsOwn(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views != null) return views;
        return ENDED.containsKey(svc) ? ended(svc) : start(svc, WindowStates.inMemory(), Later.REAL, CLOCK);
    }

    /** {@code svc}'s from now, its places in {@code states} and its timers on {@code later} (tests: before anything asks {@link #of}). */
    public static WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock) {
        return start(svc, states, later, clock, Storage.SHARED, Core::updates);
    }

    /** The same, the core's blocking work (a sign-in's calls to a bridge, Chrome) run on {@code work} (tests: at once). */
    public static WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock, Executor work) {
        return start(svc, states, later, clock, Storage.SHARED, Core::updates, work);
    }

    /** The same, the banner reading {@code disk} and the update line {@code updates} (tests). */
    static WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk,
                             Supplier<AppUpdates> updates) {
        return start(svc, states, later, clock, disk, updates, r -> Thread.ofVirtual().name("core-work").start(r));
    }

    private static synchronized WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk,
                                                  Supplier<AppUpdates> updates, Executor work) {
        forget(svc);
        ENDED.remove(svc); // started again (a test's own): live views from now
        WindowViews views = new WindowViews(svc, states, later, clock, disk, updates, work);
        BY_SERVICE.put(svc, new WeakReference<>(views));
        svc.onSaveFailure(views::saveFailed); // the session holds these views (not only their toasts) while it lives
        views.heard.hear();
        return views;
    }

    private void saveFailed(String text) { toasts.tellAll(text); }

    /** The session ended: every window leaves the page it shows (a sign-in waiting in the browser stops, what was typed goes). */
    private synchronized void leaveAll() {
        settingsShown.forEach((window, page) -> book.page(page).left(window));
        settingsShown.clear();
    }

    /** {@code svc}'s views are let go (its session ended): no window hears anything more from them. */
    public static synchronized void forget(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.remove(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (!ENDED.containsKey(svc)) ENDED.put(svc, new WeakReference<>(null));
        if (views == null) return;
        svc.onSaveFailure(null);
        views.heard.unhear();
        views.stopAll();
    }

    /** Every part stopped for good: nothing is heard, followed or started from now, whoever asks. */
    private void stopAll() {
        stopped = true;
        leaveAll();
        changes.stop();
        listChanges.stop();
        opening.stop();
        offers.stop();
        settingsChanges.stop();
        lookChanges.stop();
        steps.values().forEach(Steps::clear);
        useSession(null);
        signIns.stop();
        openChats.stop();
        composing.stop();
        List<NewChats> all;
        synchronized (newChats) {
            all = List.copyOf(newChats.values());
            newChats.clear();
        }
        all.forEach(NewChats::end);
    }

    /** Whether these views were stopped (their session ended). */
    boolean stopped() { return stopped; }

    /**
     * The session these views' settings sign out of and whose cloud they draw, from now (null: none); while a window
     * shows a page that draws the cloud, the settings are drawn again when it changes, and while a list listens, the
     * rail's gear. The lists say at once whether an empty inbox can recover from its cloud.
     */
    public void useSession(@Nullable Session s) {
        session = s;
        followCloud();
        gear.sourceChanged();
        openChats.kept().sessionChanged();
        changes.sessionChanged();
        listChanges.soon();
    }

    /** The cloud moved: the rail's gear is drawn again with the list. */
    private void railMoved() { listChanges.soon(); }

    /** The bridges' releases moved: the gear's "!" with the list, and the settings shown (Redes lists them). */
    private void bridgesMoved() {
        listChanges.soon();
        settingsChanges.tell();
    }

    /** Whether {@code window} shows a page that draws the cloud as it goes ({@code PageMaker.followsCloud}). */
    private void showsCloud(String window, boolean shows) {
        if (shows) onCloudPages.add(window);
        else onCloudPages.remove(window);
        followCloud();
    }

    /** {@code window} moved to {@code place}: its settings page and its sign-in follow. */
    private void moved(String window, Place place) {
        placed(window);
        signIns.placed(window, place);
        composing.moved(window, place);
        NewChats n;
        synchronized (newChats) {
            n = newChats.get(window);
        }
        if (n != null) n.placed(place);
    }

    /**
     * {@code window} moved: another settings page shown leaves the one before, and a sheet that isn't Settings any more
     * (closed, or another sheet) leaves Settings, whichever window or role moved it. It reads the place as it is now, so
     * moves told out of order (two threads) settle on the last.
     */
    private synchronized void placed(String window) {
        Sheet sheet = states.of(window).place().sheet();
        if (sheet.kind() != Sheet.Kind.SETTINGS) {
            leftSettings(window);
            return;
        }
        String was = settingsShown.put(window, sheet.page());
        if (was != null && !was.equals(sheet.page())) book.page(was).left(window);
        hearsCloud(window, sheet);
    }

    /**
     * {@code window} draws its settings, or listens to them: the page its place shows is noted, though no move said so
     * yet (a place restored, a tab reloaded on it), so it's left when the window moves; and the cloud is heard only while
     * it listens on a page that follows it. Read under the same lock as a move, so neither undoes the other.
     */
    synchronized void shows(String window) {
        Sheet sheet = states.of(window).place().sheet();
        if (sheet.kind() == Sheet.Kind.SETTINGS) settingsShown.putIfAbsent(window, sheet.page());
        hearsCloud(window, sheet);
    }

    private void hearsCloud(String window, Sheet sheet) {
        showsCloud(window, sheet.kind() == Sheet.Kind.SETTINGS && settingsChanges.listens(window)
                && book.page(sheet.page()).followsCloud());
    }

    /** {@code window} went: its settings are left, and its sign-in kept only for a while ({@link SignInWindows#gone}). */
    private void gone(String window) {
        leftSettings(window);
        signIns.gone(window);
        openChats.gone(window);
        pickings.gone(window);
        composing.gone(window);
        held.remove(window);
        NewChats n;
        synchronized (newChats) {
            n = newChats.remove(window);
        }
        if (n != null) n.end();
    }

    /** {@code window} left Settings, or went: what its page waited for stops, and its steps end and are wiped. */
    private synchronized void leftSettings(String window) {
        String was = settingsShown.remove(window);
        if (was != null) book.page(was).left(window);
        showsCloud(window, false);
        Steps left = steps.remove(window);
        if (left != null) left.clear();
    }

    /** The cloud heard only while a window shows it and there's a session: nobody looking, nothing listens. */
    private synchronized void followCloud() {
        Session s = session;
        CloudSync want = onCloudPages.isEmpty() || s == null ? null : s.cloud();
        CloudSync was = cloudFollowed;
        if (want == was) return;
        if (was != null) was.removeListener(onCloud);
        cloudFollowed = want;
        if (want != null) want.addListener(onCloud);
    }

    /** What a snapshot shows that the demo's chats don't have by themselves. */
    public SnapshotDemos demos() { return demos; }

    /** What hears the places for these views (tests). */
    BiConsumer<String, Place> heard() { return heard; }

    /** Whether the cloud is heard now (tests). */
    synchronized boolean followsCloud() { return cloudFollowed != null; }

    /** The session, if one was given. */
    @Nullable Session session() { return session; }

    /** The session's cloud, or null for none: an empty inbox offers to recover from it. */
    @Nullable CloudSync cloud() {
        Session s = session;
        return s == null ? null : s.cloud();
    }

    /** {@code window}'s place in the core. */
    public WindowState place(String window) { return states.of(window); }

    /** {@code window}'s roles: its place, its bars, its chat list, its settings, its look, its sign-in, its new chat, its older chats, its commands, its open chat and its box with what's around it. */
    public WindowRoles roles(String window) {
        return new WindowRoles(place(window), bars(window), list(window), settings(window), look(window),
                signIns(window), newChat(window), older(window), commands(window), timeline(window), composing.box(window),
                composing.writing(window), composing.forwards(window), composing.picks(window));
    }

    /**
     * {@link #roles}, for a window served in-process: it keeps them and calls them directly, so what they hold (its box,
     * its AI, its picks, its new chat) is never let go for room while it's there.
     */
    public WindowRoles heldRoles(String window) {
        hold(window);
        return roles(window);
    }

    /**
     * {@code window} is the Java window (in-process, or its own program on this disk): what it's served is never let go
     * for room by other windows (web tabs, each a window of its own) until it goes.
     */
    public void hold(String window) {
        if (held.add(window)) composing.hold(window);
    }

    /** {@code window}'s commands: the command bar, and what a key's action does in the core. */
    public app.unichat.api.Commands commands(String window) {
        return new WindowCommands(this, window);
    }

    /** {@code window}'s open chat: its messages' menus, rows, pins and history as the core draws them. */
    public app.unichat.api.Timeline timeline(String window) {
        return new Timelines(this, window);
    }

    /** The session's message boxes, the AI around them, forwards, and emoji, stickers and GIFs, by window. */
    public app.unichat.service.compose.Composing composing() { return composing; }

    /** {@code window}'s new chat: one per window while it's there, started afresh each time its sheet opens. */
    public app.unichat.api.NewChat newChat(String window) {
        if (stopped) return new NewChats(this, window); // kept nowhere, and it never starts: its session ended
        NewChats n;
        NewChats gone = null;
        synchronized (newChats) {
            n = newChats.get(window);
            if (n == null) {
                if (newChats.size() >= WindowStates.PLACES_KEPT) {
                    // The one used longest ago; a held window's is never let go for room.
                    String eldest = newChats.keySet().stream().filter(w -> !held.contains(w)).findFirst().orElse(null);
                    if (eldest != null) gone = newChats.remove(eldest);
                }
                n = new NewChats(this, window);
                newChats.put(window, n);
            }
        }
        if (gone != null) gone.end(); // outside the lock: ending calls the service
        return n;
    }

    /** How many windows' new chats are kept now (tests). */
    int newChatsKept() {
        synchronized (newChats) {
            return newChats.size();
        }
    }

    /** {@code window}'s "Load older chats": the sheet its place shows, and Load. */
    public app.unichat.api.LoadOlderChats older(String window) {
        return new OlderChatsAsks(this, window);
    }

    /** {@code window}'s chat list. */
    public ChatList list(String window) {
        return lists(window);
    }

    /** {@code window}'s chat list, for the core's own reading of it ({@link ChatLists#read}). */
    ChatLists lists(String window) {
        return new ChatLists(this, window);
    }

    /** {@code window}'s sign-in: it runs while the window's sheet is the settings' {@code addAccount} page. */
    public SignIns signIns(String window) {
        return signIns.of(window);
    }

    /** The windows' open chats. */
    OpenChats openChats() { return openChats; }

    /** What each window is picking. */
    Pickings pickings() { return pickings; }

    /** Where the core's blocking work runs. */
    Executor work() { return work; }

    /** {@code window}'s bars. */
    public Bars bars(String window) {
        return new WindowBars(this, window);
    }

    /** {@code window}'s look. */
    public app.unichat.api.Appearance look(String window) { return new WindowLook(lookChanges, window); }

    /** {@code window}'s settings: the pages, the one it shows, and the step it is on. */
    public SettingsPages settings(String window) {
        return new WindowSettings(this, window);
    }

    /** What the core says to its windows as toasts. */
    public Toasts toasts() { return toasts; }

    /** The pages from now (tests: pages of their own). */
    void useBook(Book pages) { book = pages; }

    /** The pages every window's settings show. */
    Book book() { return book; }

    /** The timers every part of these views runs on. */
    Later later() { return later; }

    /** The clock every part of these views reads. */
    Clock clock() { return clock; }

    ChatService service() { return svc; }

    WindowStates states() { return states; }

    Storage disk() { return disk; }

    AppUpdates updates() { return updates.get(); }

    BarChanges changes() { return changes; }

    /** Every window's sign-in. */
    SignInWindows signInWindows() { return signIns; }

    ListChanges listChanges() { return listChanges; }

    SpaceOffers offers() { return offers; }

    /** The servers' trees, built once per change of the session's chats. */
    SpaceTrees trees() { return trees; }

    ChatOpening opening() { return opening; }

    SpaceJoins joins() { return joins; }

    SettingsChanges settingsChanges() { return settingsChanges; }

    /** {@code window}'s steps, kept while it shows Settings. */
    Steps steps(String window) { return steps.computeIfAbsent(window, w -> new Steps()); }
}

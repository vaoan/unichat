package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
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
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A session's roles that are each window's own ({@link WindowRoles}), one set per service: every window, the Java one and
 * the web's, gets its place and its bars from here, so each draws what the core decides. The session holds it (its
 * preferences' failures go to every window), and so does each window's role; it never holds the session alive.
 */
public final class WindowViews {
    private static final Map<ChatService, WeakReference<WindowViews>> BY_SERVICE = new WeakHashMap<>();

    private final ChatService svc;
    private final WindowStates states;
    private final Later later;
    private final Clock clock;
    private final Storage disk;
    private final Supplier<AppUpdates> updates;
    private final Toasts toasts;
    private final BarChanges changes;
    private final SettingsChanges settingsChanges;
    /** The look's changes, told apart from the settings' (each window has one listener of each). */
    private final SettingsChanges lookChanges;
    private volatile Book book = Book.standard();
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

    private WindowViews(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk, Supplier<AppUpdates> updates) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.clock = clock;
        this.disk = disk;
        this.updates = updates;
        this.toasts = new Toasts(svc::preferencesWarning);
        this.changes = new BarChanges(svc, disk, updates);
        this.settingsChanges = new SettingsChanges(later, svc);
        this.onCloud = settingsChanges::tell;
        this.lookChanges = new SettingsChanges(later);
        this.heard = new Heard(this, states);
    }

    /**
     * The places and windows gone, heard for views it holds weakly (the shared places would otherwise keep every
     * session's views, and its service, for good): once they're let go, it takes itself away.
     */
    private static final class Heard implements BiConsumer<String, Place>, Consumer<String> {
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
            else v.placed(window);
        }

        @Override
        public void accept(String window) {
            WindowViews v = views.get();
            if (v == null) unhear();
            else v.leftSettings(window);
        }

        void hear() {
            states.addPlaceListener(this);
            states.addGoneListener(this);
        }

        void unhear() {
            states.removePlaceListener(this);
            states.removeGoneListener(this);
        }
    }

    /** {@code svc}'s, made the first time it's asked: every window's place in {@link WindowStates#shared}, the real clock in this computer's zone. */
    public static synchronized WindowViews of(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        return views != null ? views : start(svc, WindowStates.shared(), Later.REAL, Clock.system(ZoneId.systemDefault()));
    }

    /** {@code svc}'s from now, its places in {@code states} and its timers on {@code later} (tests: before anything asks {@link #of}). */
    public static WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock) {
        return start(svc, states, later, clock, Storage.SHARED, Core::updates);
    }

    /** The same, the banner reading {@code disk} and the update line {@code updates} (tests). */
    static synchronized WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk,
                                          Supplier<AppUpdates> updates) {
        forget(svc);
        WindowViews views = new WindowViews(svc, states, later, clock, disk, updates);
        BY_SERVICE.put(svc, new WeakReference<>(views));
        svc.onSaveFailure(views::saveFailed); // the session holds these views (not only their toasts) while it lives
        views.heard.hear();
        return views;
    }

    private void saveFailed(String text) { toasts.tellAll(text); }

    /** {@code svc}'s views are let go (its session ended): no window hears anything more from them. */
    public static synchronized void forget(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.remove(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views == null) return;
        svc.onSaveFailure(null);
        views.heard.unhear();
        views.changes.stop();
        views.settingsChanges.stop();
        views.lookChanges.stop();
        views.steps.values().forEach(Steps::clear);
        views.useSession(null);
    }

    /**
     * The session these views' settings sign out of and whose cloud they draw, from now (null: none); while a window
     * shows a page that draws the cloud, the settings are drawn again when it changes.
     */
    public void useSession(@Nullable Session s) {
        session = s;
        followCloud();
    }

    /** Whether {@code window} shows a page that draws the cloud as it goes ({@code PageMaker.followsCloud}). */
    private void showsCloud(String window, boolean shows) {
        if (shows) onCloudPages.add(window);
        else onCloudPages.remove(window);
        followCloud();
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

    /**
     * {@code window} stopped listening to its settings (it closed them): the page it showed is left, once (a move after
     * this leaves nothing again), and the cloud is no longer heard for it.
     */
    synchronized void stopsListening(String window) {
        Sheet sheet = states.of(window).place().sheet();
        String was = settingsShown.remove(window);
        String page = was != null ? was : sheet.kind() == Sheet.Kind.SETTINGS ? sheet.page() : null;
        if (page != null) book.page(page).left(window);
        hearsCloud(window, sheet);
    }

    private void hearsCloud(String window, Sheet sheet) {
        showsCloud(window, sheet.kind() == Sheet.Kind.SETTINGS && settingsChanges.listens(window)
                && book.page(sheet.page()).followsCloud());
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

    /** What hears the places for these views (tests). */
    BiConsumer<String, Place> heard() { return heard; }

    /** Whether the cloud is heard now (tests). */
    synchronized boolean followsCloud() { return cloudFollowed != null; }

    /** The session, if one was given. */
    @Nullable Session session() { return session; }

    /** {@code window}'s roles: its place and its bars. */
    public WindowRoles roles(String window) {
        return new WindowRoles(states.of(window), bars(window), settings(window), look(window));
    }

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

    SettingsChanges settingsChanges() { return settingsChanges; }

    /** {@code window}'s steps, kept while it shows Settings. */
    Steps steps(String window) { return steps.computeIfAbsent(window, w -> new Steps()); }
}

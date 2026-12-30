package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.service.pages.Context;
import app.unichat.service.pages.Drawn;
import app.unichat.service.pages.Steps;
import app.unichat.service.pages.TelegramKeysGroup;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every window's sign-in for one session's views: it follows the places, so a sign-in starts when a window's sheet
 * becomes {@code addAccount} (whoever set it: the picker, the rail, an alert) and ends when it leaves it. A window that
 * goes away keeps its sign-in, and finds it again; one whose place was kept from an earlier run of the core starts it
 * again when it asks.
 */
final class SignInWindows {
    /** The settings page "back" from the picker leads to. */
    static final String ACCOUNTS = app.unichat.service.pages.Book.ACCOUNTS;

    private final WindowViews views;
    private final Map<String, WindowSignIns> running = new ConcurrentHashMap<>();
    private final Map<String, Runnable> heard = new ConcurrentHashMap<>();
    private final Map<String, Boolean> embeds = new ConcurrentHashMap<>();
    /** The flow each window's next sign-in to its network starts at ({@link #showAt}), until that sign-in takes it. */
    private final Map<String, FirstFlow> firstFlows = new ConcurrentHashMap<>();
    /** Telegram's keys as each window types them on its sign-in: the Networks page's group, an instance of its own. */
    private final TelegramKeysGroup telegramKeys = new TelegramKeysGroup();

    /** The sign-ins left with a secret sent, every window's. */
    private final LeftSignIns lefts;

    /** The places are heard for these sign-ins by their views ({@link WindowViews}), which tell {@link #placed}. */
    SignInWindows(WindowViews views) {
        this.views = views;
        this.lefts = new LeftSignIns(views.later());
    }

    LeftSignIns lefts() { return lefts; }

    /** {@code window}'s sign-in, as the window calls it. */
    SignIns of(String window) { return new ForWindow(window); }

    /** How long a window gone keeps its sign-in for when it comes back (a tab reloaded, its program started again). */
    static final long KEPT_MS = 10 * 60_000L;
    /** What stops each gone window's sign-in at its deadline, until it's back. */
    private final Map<String, Runnable> leaving = new ConcurrentHashMap<>();

    /** {@code window} went: its sign-in waits {@link #KEPT_MS} for it, and ends if it isn't back by then. */
    void gone(String window) {
        if (!running.containsKey(window)) return; // no sign-in to keep
        Runnable[] mine = new Runnable[1];
        mine[0] = views.later().after(KEPT_MS, () -> {
            leaving.remove(window, mine[0]); // a newer deadline stays
            if (views.states().present().contains(window)) return; // back: it goes on
            WindowSignIns s = running.remove(window);
            if (s != null) s.end();
        });
        Runnable was = leaving.put(window, mine[0]);
        if (was != null) was.run(); // gone again: the deadline counts from now
    }

    /** The session ended: every sign-in stops. */
    void stop() {
        running.values().forEach(WindowSignIns::end);
        running.clear();
        lefts.stop(); // after the runs: leaving them may have started watches
        heard.clear();
        leaving.values().forEach(Runnable::run); // no deadline left waiting
        leaving.clear();
    }

    ChatService service() { return views.service(); }

    WindowStates states() { return views.states(); }

    SignInPlans.Plan plan(Network n) { return SignInPlans.plan(views.service(), n, Core.telegramKeys(), Core.browserSignIn()); }

    /** The core's clock. */
    java.time.Clock clock() { return views.clock(); }

    /** The core's timers. */
    app.unichat.support.Later later() { return views.later(); }

    /** Where the core's blocking work runs. */
    java.util.concurrent.Executor work() { return views.work(); }

    /** Says {@code text} to {@code window} as a toast. */
    void toast(String window, String text) { views.toasts().tell(window, text); }

    /** The sources of a cookie step for {@code window}'s sign-in to {@code n}. */
    CookieSources cookies(String window, Network n) {
        return new CookieSources(n, Core.browserSignIn(), embeds(window), views.work());
    }

    TelegramKeysGroup telegramKeys() { return telegramKeys; }

    /** What a group is drawn with for {@code window}, as settings draw a page; {@code changed} draws it again. */
    Context context(String window, Runnable changed) {
        return new Context(views.service(), window, views.states().of(window), text -> toast(window, text), views.session(),
                views.later(), views.clock(), new Steps(), changed, views.states().onThisDisk(window));
    }

    /** Whether {@code window} said it can sign in to a site inside itself. */
    boolean embeds(String window) { return embeds.getOrDefault(window, false); }

    /** {@code window}'s sheet becomes the sign-in to {@code n} (the picker for null). */
    void show(String window, @Nullable Network n) {
        views.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, n, SignIns.PAGE));
    }

    /**
     * {@code window}'s sheet becomes the sign-in to {@code n}, started at once at the bridge's flow {@code flowId} when it
     * offers it (a phone-link notice: its QR code). The flow goes with this move: the sign-in to {@code n} it starts takes
     * it, whichever thread tells the move; a sheet already there starts nothing, and keeps its choice of ways.
     */
    void showAt(String window, Network n, String flowId) {
        WindowState.Sheet sheet = new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, n, SignIns.PAGE);
        WindowState place = views.states().of(window);
        if (sheet.equals(place.place().sheet())) return;
        firstFlows.put(window, new FirstFlow(n, flowId));
        place.showSheet(sheet);
    }

    /** The flow {@code window}'s sign-in to {@code n} starting now goes straight to, taken once; null for the choice of ways. */
    @Nullable String takeFirstFlow(String window, Network n) {
        FirstFlow f = firstFlows.get(window);
        if (f == null || f.network() != n || !firstFlows.remove(window, f)) return null;
        return f.flowId();
    }

    /** A flow asked for the sign-in to a network. */
    private record FirstFlow(Network network, String flowId) {}

    /** {@code window}'s view changed. */
    void tell(String window) {
        Runnable l = heard.get(window);
        if (l != null) l.run();
    }

    private static boolean adding(WindowState.Sheet s) {
        return s.kind() == WindowState.Sheet.Kind.SETTINGS && SignIns.PAGE.equals(s.page());
    }

    /** {@code window} moved to {@code place}: on the sign-in's page it runs, off it it ends. */
    void placed(String window, WindowState.Place place) {
        if (adding(place.sheet())) {
            running.computeIfAbsent(window, w -> new WindowSignIns(w, this)).enter(place.sheet().network());
        } else {
            firstFlows.remove(window); // off the sign-in: a flow asked for a move never told isn't kept for a later one
            WindowSignIns gone = running.remove(window);
            if (gone != null) gone.end();
        }
    }

    /** {@code window}'s sign-in, started again if its kept place says it was signing in; null when it isn't. */
    private @Nullable WindowSignIns current(String window) {
        WindowSignIns now = running.get(window);
        if (now != null) return now;
        WindowState.Place place = views.states().of(window).place();
        if (!adding(place.sheet())) return null;
        placed(window, place);
        return running.get(window);
    }

    /** One window's calls. */
    private final class ForWindow implements SignIns {
        private final String window;

        ForWindow(String window) {
            this.window = window;
        }

        @Override
        public View view() {
            WindowSignIns now = current(window);
            return now == null ? View.NONE : now.view();
        }

        @Override
        public void start(@Nullable Network n) {
            show(window, n);
            var _ = current(window); // the same sheet as before isn't a change: started here if it isn't running
        }

        @Override
        public void choose(String choiceId) {
            WindowSignIns now = current(window);
            if (now != null) now.choose(choiceId);
        }

        @Override
        public void submit(Map<String, String> values) {
            WindowSignIns now = current(window);
            if (now != null) now.submit(values);
        }

        @Override
        public void useCookieFile(Path file) {
            WindowSignIns now = current(window);
            if (now != null) now.useCookieFile(file);
            else app.unichat.support.UploadFolder.discard(file); // no sign-in asked for it
        }

        @Override
        public void set(String itemId, String value) {
            WindowSignIns now = current(window);
            if (now == null) throw Drawn.gone();
            now.set(itemId, value);
        }

        @Override
        public CompletableFuture<String> press(String itemId, String option) {
            WindowSignIns now = current(window);
            if (now == null) throw Drawn.gone();
            return now.press(itemId, option);
        }

        @Override
        public boolean seen(Seen seen) {
            WindowSignIns now = current(window);
            return now == null || now.seen(seen);
        }

        @Override
        public void back() {
            WindowSignIns now = current(window);
            if (now != null) now.back();
        }

        @Override public void canEmbedSites(boolean yes) { embeds.put(window, yes); }

        @Override
        public void onChanged(@Nullable Runnable l) {
            if (l == null) heard.remove(window);
            else heard.put(window, l);
        }
    }
}

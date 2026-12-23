package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Every window's sign-in for one session's views: it follows the places, so a sign-in starts when a window's sheet
 * becomes {@code addAccount} (whoever set it: the picker, the rail, an alert) and ends when it leaves it. A window that
 * goes away keeps its sign-in, and finds it again; one whose place was kept from an earlier run of the core starts it
 * again when it asks.
 */
final class SignInWindows {
    /** The settings page "back" from the picker leads to. */
    static final String ACCOUNTS = "accounts";

    private final WindowViews views;
    private final Map<String, WindowSignIns> running = new ConcurrentHashMap<>();
    private final Map<String, Runnable> heard = new ConcurrentHashMap<>();
    private final Map<String, Boolean> embeds = new ConcurrentHashMap<>();
    private final BiConsumer<String, WindowState.Place> placed;

    SignInWindows(WindowViews views) {
        this.views = views;
        this.placed = new Following(this, views.states());
        views.states().addPlaceListener(placed);
    }

    /** {@code window}'s sign-in, as the window calls it. */
    SignIns of(String window) { return new ForWindow(window); }

    /** Whether {@code window} has a sign-in running. */
    boolean signingIn(String window) { return running.containsKey(window); }

    /** The session ended: no place is followed and every sign-in stops. */
    void stop() {
        views.states().removePlaceListener(placed);
        running.values().forEach(WindowSignIns::end);
        running.clear();
        heard.clear();
    }

    ChatService service() { return views.service(); }

    WindowStates states() { return views.states(); }

    SignInPlans.Plan plan(Network n) { return SignInPlans.plan(views.service(), n, Core.telegramKeys(), Core.browserSignIn()); }

    /** The core's clock. */
    java.time.Clock clock() { return views.clock(); }

    /** Where the core's blocking work runs. */
    java.util.concurrent.Executor work() { return views.work(); }

    /** Says {@code text} to {@code window} as a toast. */
    void toast(String window, String text) { views.toasts().tell(window, text); }

    /** The sources of a cookie step for {@code window}'s sign-in to {@code n}. */
    CookieSources cookies(String window, Network n) {
        return new CookieSources(n, Core.browserSignIn(), embeds(window), views.work());
    }

    /** Whether {@code window} said it can sign in to a site inside itself. */
    boolean embeds(String window) { return embeds.getOrDefault(window, false); }

    /** {@code window}'s sheet becomes the sign-in to {@code n} (the picker for null). */
    void show(String window, @Nullable Network n) {
        views.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, n, WindowBars.ADD_ACCOUNT));
    }

    /** {@code window}'s view changed. */
    void tell(String window) {
        Runnable l = heard.get(window);
        if (l != null) l.run();
    }

    private static boolean adding(WindowState.Sheet s) {
        return s.kind() == WindowState.Sheet.Kind.SETTINGS && WindowBars.ADD_ACCOUNT.equals(s.page());
    }

    private void placed(String window, WindowState.Place place) {
        if (adding(place.sheet())) {
            running.computeIfAbsent(window, w -> new WindowSignIns(w, this)).enter(place.sheet().network());
        } else {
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

    /**
     * Hears the places for these sign-ins without holding them: the places are every session's, and a session's views
     * never live longer than the session ({@link WindowViews}). Once they are gone it stops listening.
     */
    private static final class Following implements BiConsumer<String, WindowState.Place> {
        private final java.lang.ref.WeakReference<SignInWindows> of;
        private final WindowStates states;

        Following(SignInWindows of, WindowStates states) {
            this.of = new java.lang.ref.WeakReference<>(of);
            this.states = states;
        }

        @Override
        public void accept(String window, WindowState.Place place) {
            SignInWindows all = of.get();
            if (all == null) states.removePlaceListener(this);
            else all.placed(window, place);
        }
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
        public void captured(Map<String, String> values) {
            WindowSignIns now = current(window);
            if (now != null) now.captured(values);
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

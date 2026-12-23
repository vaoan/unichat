package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.Core;
import app.unichat.api.WindowRoles;
import app.unichat.support.Later;
import app.unichat.support.Storage;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;
import java.util.Map;
import java.util.WeakHashMap;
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

    private WindowViews(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk, Supplier<AppUpdates> updates) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.clock = clock;
        this.disk = disk;
        this.updates = updates;
        this.toasts = new Toasts(svc::preferencesWarning);
        this.changes = new BarChanges(svc, disk, updates);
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
        svc.onSaveFailure(views.toasts::tellAll); // the session holds these views while it saves
        return views;
    }

    /** {@code svc}'s views are let go (its session ended): no window hears anything more from them. */
    public static synchronized void forget(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.remove(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views == null) return;
        svc.onSaveFailure(null);
        views.changes.stop();
    }

    /** {@code window}'s roles: its place and its bars. */
    public WindowRoles roles(String window) {
        return new WindowRoles(states.of(window), bars(window));
    }

    /** {@code window}'s bars. */
    public Bars bars(String window) {
        return new WindowBars(this, window);
    }

    /** What the core says to its windows as toasts. */
    public Toasts toasts() { return toasts; }

    /** The timers every part of these views runs on. */
    Later later() { return later; }

    /** The clock every part of these views reads. */
    Clock clock() { return clock; }

    ChatService service() { return svc; }

    WindowStates states() { return states; }

    Storage disk() { return disk; }

    AppUpdates updates() { return updates.get(); }

    BarChanges changes() { return changes; }
}

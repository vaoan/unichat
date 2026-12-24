package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.ChatList;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.WindowRoles;
import app.unichat.support.Later;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * A session's roles that are each window's own ({@link WindowRoles}), one set per service: every window, the Java one and
 * the web's, gets its place, its bars and its chat list from here, so each draws what the core decides. The session holds it (its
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
    private final ListChanges listChanges;
    private final SpaceOffers offers;
    private final ChatOpening opening;
    private final SpaceJoins joins;
    /** The session's cloud, or null for none: an empty inbox offers to recover from it. */
    private volatile @Nullable CloudSync cloud;

    private WindowViews(ChatService svc, WindowStates states, Later later, Clock clock, Storage disk, Supplier<AppUpdates> updates) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.clock = clock;
        this.disk = disk;
        this.updates = updates;
        this.toasts = new Toasts(svc::preferencesWarning);
        this.changes = new BarChanges(svc, disk, updates);
        this.listChanges = new ListChanges(svc, states, later, List.of(new Reading(svc, states), new ArchiveOpen(svc, states, later),
                new OpenChatGone(svc, states)));
        this.offers = new SpaceOffers(svc, later, toasts, listChanges::soon);
        this.opening = new ChatOpening(this);
        this.joins = new SpaceJoins(this);
    }

    /** {@code svc}'s, made the first time it's asked: every window's place in {@link WindowStates#shared}, the real clock in this computer's zone. */
    public static synchronized WindowViews of(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        return views != null ? views : start(svc, WindowStates.shared(), Later.REAL, Clock.system(ZoneId.systemDefault()));
    }

    /**
     * {@code svc}'s views, started with their places kept only in memory if it has none yet: a window of a test's own,
     * whose place and drafts no other test reads (the core's file is shared by every service of a run).
     */
    public static synchronized WindowViews ofItsOwn(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.get(svc);
        WindowViews views = kept == null ? null : kept.get();
        return views != null ? views : start(svc, WindowStates.inMemory(), Later.REAL, Clock.system(ZoneId.systemDefault()));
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
        // The listener holds the views themselves, not only their toasts: through it the session keeps them as long as it
        // lives, so what the core set on them (the places they're over, the cloud) is never lost to a collection.
        svc.onSaveFailure(warning -> views.toasts.tellAll(warning)); // NOPMD: LambdaCanBeMethodReference, a reference would hold only the toasts
        return views;
    }

    /** {@code svc}'s views are let go (its session ended): no window hears anything more from them. */
    public static synchronized void forget(ChatService svc) {
        WeakReference<WindowViews> kept = BY_SERVICE.remove(svc);
        WindowViews views = kept == null ? null : kept.get();
        if (views == null) return;
        svc.onSaveFailure(null);
        views.changes.stop();
        views.listChanges.stop();
        views.opening.stop();
    }

    /** {@code window}'s roles: its place, its bars and its chat list. */
    public WindowRoles roles(String window) {
        return new WindowRoles(states.of(window), bars(window), list(window));
    }

    /** {@code window}'s chat list. */
    public ChatList list(String window) {
        return new ChatLists(this, window);
    }

    /** The session's cloud from now ({@code c}), or none: the lists say so at once. */
    public void useCloud(@Nullable CloudSync c) {
        cloud = c;
        listChanges.soon();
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

    ListChanges listChanges() { return listChanges; }

    SpaceOffers offers() { return offers; }

    ChatOpening opening() { return opening; }

    SpaceJoins joins() { return joins; }

    @Nullable CloudSync cloud() { return cloud; }
}

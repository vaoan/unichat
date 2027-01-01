package app.unichat.service;

import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Something the rail's gear draws ({@link RailViews}: the session's cloud, the bridges' releases), heard only while a
 * window listens to its list, each change told with {@code changed}. Nobody listening, or nothing to hear, nothing is
 * heard: the views of an ended session are never held by what outlives them.
 */
final class GearFollower<T> implements WindowFollower {
    private final Supplier<@Nullable T> source;
    private final BiConsumer<T, Runnable> add;
    private final BiConsumer<T, Runnable> remove;
    private final Set<String> listening = ConcurrentHashMap.newKeySet();
    /** What each change runs (the views' own: it holds them). */
    private final Runnable changed;
    private @Nullable T followed; // guarded by this
    /**
     * What hears {@link #followed}, holding this weakly: the bridges' releases are the core's and outlive every session, and
     * held its views (and its service) while a window listened, ended or not. Guarded by this.
     */
    private @Nullable Runnable heard;

    GearFollower(Supplier<@Nullable T> source, BiConsumer<T, Runnable> add, BiConsumer<T, Runnable> remove, Runnable changed) {
        this.source = source;
        this.add = add;
        this.remove = remove;
        this.changed = changed;
    }

    @Override
    public synchronized void listening(String window, boolean on) {
        if (on) listening.add(window);
        else listening.remove(window);
        follow();
    }

    @Override
    public synchronized void stop() {
        listening.clear();
        follow();
    }

    /** What's heard may be another now (the session, and so its cloud, changed): that one is heard instead. */
    synchronized void sourceChanged() {
        follow();
    }

    private void follow() {
        T want = listening.isEmpty() ? null : source.get();
        T was = followed;
        if (want == was) return;
        Runnable before = heard;
        if (was != null && before != null) remove.accept(was, before);
        followed = want;
        heard = null;
        if (want != null) {
            BiConsumer<T, Runnable> rm = remove; // the listener holds the source and how to leave it, never this
            Runnable now = app.unichat.support.WeakListener.<GearFollower<T>>of(this, GearFollower::tell, l -> rm.accept(want, l));
            heard = now;
            add.accept(want, now);
        }
    }

    private void tell() {
        changed.run();
    }
}

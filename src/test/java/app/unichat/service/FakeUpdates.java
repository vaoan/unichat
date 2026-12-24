package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Release;
import app.unichat.api.UpdateCheck;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** An update check holding one release ({@link #RELEASE}), which records what is dismissed and tells its listeners. */
public final class FakeUpdates implements AppUpdates {
    public static final Release RELEASE = new Release("v1.5.0", "https://github.com/example/releases/1.5.0");

    private final List<Consumer<@Nullable Release>> listeners = new CopyOnWriteArrayList<>();
    private final List<Release> dismissed = new CopyOnWriteArrayList<>();
    private volatile @Nullable Release pending = RELEASE;

    @Override public @Nullable Release pending() { return pending; }

    /** What was dismissed, in order. */
    public List<Release> dismissed() { return List.copyOf(dismissed); }

    /** Whether anything listens to it now. */
    public boolean heard() { return !listeners.isEmpty(); }

    @Override public void dismiss(Release r) {
        dismissed.add(r);
        pending = null;
        listeners.forEach(l -> l.accept(null));
    }

    private volatile CompletableFuture<UpdateCheck> next = CompletableFuture.completedFuture(new UpdateCheck(UpdateCheck.Outcome.UP_TO_DATE, null));
    private final java.util.concurrent.atomic.AtomicInteger settingChanges = new java.util.concurrent.atomic.AtomicInteger();

    /** What the next check answers (held until completed, if it isn't yet). */
    public void answer(CompletableFuture<UpdateCheck> check) { next = check; }

    /** How many times the setting was said to have changed. */
    public int settingChanges() { return settingChanges.get(); }

    @Override public CompletableFuture<UpdateCheck> checkNow() { return next; }

    @Override public void settingChanged() { settingChanges.incrementAndGet(); }

    @Override public void addListener(Consumer<@Nullable Release> l) { listeners.add(l); }

    @Override public void removeListener(Consumer<@Nullable Release> l) { listeners.remove(l); }
}

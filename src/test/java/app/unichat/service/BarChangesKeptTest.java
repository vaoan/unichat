package app.unichat.service;

import app.unichat.Collected;
import app.unichat.api.AppUpdates;
import app.unichat.api.Release;
import app.unichat.api.UpdateCheck;
import app.unichat.support.ManualLater;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The update check and the disk are the app's, for its whole life: a window's bars listening to them through a session
 * never keep that session (a window closed without its view let go, a session dropped without being stopped).
 */
class BarChangesKeptTest {
    private final Storage disk = new Storage(() -> Long.MAX_VALUE, () -> 0);
    private final FakeUpdates updates = new FakeUpdates();

    @Test
    void aSessionWhoseWindowStillListensIsLetGo() {
        WeakReference<ToldService> svc = listenedToAndDropped();
        assertTrue(Collected.collected(svc), "the update check held the session through the bars' listener");
    }

    private WeakReference<ToldService> listenedToAndDropped() {
        ToldService s = new ToldService();
        WindowViews.start(s, WindowStates.inMemory(), new ManualLater(), Clock.system(ZoneId.systemDefault()), disk, () -> updates)
                .bars("w").onChanged(() -> { });
        return new WeakReference<>(s);
    }

    /** The update check across a connection already closed can't be told: the bars stop following everything else still. */
    @Test
    void stoppingLetsGoOfEverythingThoughOneCantBeTold() {
        AppUpdates gone = new AppUpdates() {
            @Override public @Nullable Release pending() { return null; }
            @Override public void dismiss(Release r) { /* nothing shown */ }
            @Override public CompletableFuture<UpdateCheck> checkNow() { return NONE.checkNow(); }
            @Override public void settingChanged() { /* nothing to look at */ }
            @Override public void addListener(Consumer<@Nullable Release> l) { /* heard nothing */ }
            @Override public void removeListener(Consumer<@Nullable Release> l) {
                throw new IllegalStateException("connection closed locally");
            }
        };
        ToldService s = new ToldService();
        WindowViews.start(s, WindowStates.inMemory(), new ManualLater(), Clock.system(ZoneId.systemDefault()), disk, () -> gone)
                .bars("w").onChanged(() -> { });
        assertTrue(bars(s), "the session followed while a window listens");
        WindowViews.forget(s);
        assertFalse(bars(s), "the session let go though the update check couldn't be told: " + s.listeners());
    }

    private static boolean bars(ToldService s) {
        return s.listeners().stream().anyMatch(n -> n.startsWith(BarChanges.class.getName()));
    }
}

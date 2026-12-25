package app.unichat.service;

import app.unichat.Collected;
import app.unichat.support.ManualLater;
import app.unichat.support.Storage;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;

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
}

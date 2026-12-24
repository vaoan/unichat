package app.unichat.service;

import app.unichat.Present;
import app.unichat.support.ManualLater;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.time.Clock;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertSame;

/** A service's views last as long as the service: what the core set on them (its places, its cloud) is never lost. */
class WindowViewsLifeTest {
    @Test
    void theViewsStartedLastAsLongAsTheirService() {
        MockChatService svc = new MockChatService();
        try {
            WindowStates states = WindowStates.inMemory();
            WeakReference<WindowViews> views = started(svc, states); // nothing but the service may hold them now
            collected();
            assertSame(states, Present.of(views.get()).states(), "the service still holds its views");
            assertSame(states, WindowViews.of(svc).states(), "asked again, they are the ones started");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    private static WeakReference<WindowViews> started(MockChatService svc, WindowStates states) {
        return new WeakReference<>(WindowViews.start(svc, states, new ManualLater(), Clock.system(ZoneId.systemDefault())));
    }

    /** Waits until a collection has run: an object nothing holds is gone. */
    @SuppressFBWarnings(value = "DM_GC", justification = "it checks what is kept after a collection (as its NOPMD says)")
    private static void collected() {
        WeakReference<Object> canary = new WeakReference<>(new Object());
        while (canary.get() != null) System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, it checks what is kept after a collection
    }
}

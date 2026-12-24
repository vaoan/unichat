package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.WindowState.Sheet;
import app.unichat.support.ManualLater;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who keeps a session's views: its service, as long as it lives; never the places every session shares. */
class WindowViewsKeptTest {
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    private final Preferences before = Core.preferences();
    @TempDir
    Path dir;

    @AfterEach
    void back() {
        Core.use(before);
    }

    /** Between a session's start and a window asking for its roles, nothing else holds its views: the service must. */
    @Test
    void aServiceKeepsItsViews() {
        MockChatService svc = new MockChatService();
        try {
            WeakReference<WindowViews> views = new WeakReference<>(start(svc));
            assertTrue(collectedAll(new WeakReference<>(new Object())), "a collection ran");
            assertNotNull(views.get(), "the service holds its views");
            assertSame(views.get(), WindowViews.of(svc), "the same views, with their session");
        } finally {
            WindowViews.forget(svc);
            Reference.reachabilityFence(svc);
        }
    }

    /** The shared places hold no session's views: once they're let go, what heard for them takes itself away. */
    @Test
    void viewsLetGoAreHeardNoMore() {
        int heardBefore = states.heard();
        WeakReference<WindowViews> views = new WeakReference<>(start(new MockChatService()));
        assertEquals(heardBefore + 2, states.heard());
        assertTrue(collectedAll(views), "the places held the views of a service gone");
        states.of("w").showSheet(new Sheet(Sheet.Kind.SETTINGS, null, "accounts"));
        assertEquals(heardBefore, states.heard(), "the first thing heard takes it away, from the places and the windows going");
    }

    private WindowViews start(MockChatService svc) {
        Core.use(new MemoryPreferences(dir));
        return WindowViews.start(svc, states, later, Clock.system(ZoneId.systemDefault()));
    }

    @SuppressFBWarnings(value = "DM_GC", justification = "it measures what is kept after a collection (as its NOPMD says)")
    private static boolean collectedAll(WeakReference<?> ref) {
        for (int round = 0; round < 50 && ref.get() != null; round++) {
            System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, it measures what is kept after a collection
        }
        return ref.get() == null;
    }
}

package app.unichat.service;

import app.unichat.Collected;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.WindowState.Sheet;
import app.unichat.support.ManualLater;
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
    private final app.unichat.api.BridgeReleases releasesBefore = Core.bridgeReleases();
    @TempDir
    Path dir;

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(releasesBefore);
    }

    /** Between a session's start and a window asking for its roles, nothing else holds its views: the service must. */
    @Test
    void aServiceKeepsItsViews() {
        MockChatService svc = new MockChatService();
        try {
            WeakReference<WindowViews> views = new WeakReference<>(start(svc));
            assertTrue(Collected.collected(new WeakReference<>(new Object())), "a collection ran");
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
        assertEquals(heardBefore + 3, states.heard(), "its places, windows gone and drafts that come");
        assertTrue(Collected.collected(views), "the places held the views of a service gone");
        states.of("w").showSheet(new Sheet(Sheet.Kind.SETTINGS, null, "accounts"));
        assertEquals(heardBefore, states.heard(), "the first thing heard takes it away, from the places and the windows going");
    }

    /**
     * A window that used the session's picks and listened to its list, chats, bars, settings and look never ties it to
     * what every session shares: the media library of the data folder (held for the run by {@code Libraries}), the
     * places, the pins and the bridges' releases (the core's).
     * Their listeners held the session's picks and views, so every service a run made stayed (293 of 304 by class 80).
     */
    @Test
    void picksAndAListHeardKeepNoSessionAlive() {
        FakeBridgeReleases releases = new FakeBridgeReleases(); // the core's, which hears the list's gear for real
        Core.use(releases);
        WeakReference<MockChatService> svc = used();
        assertTrue(releases.listening() > 0, "the list's gear heard the bridges' releases");
        assertTrue(Collected.collected(svc), "what every session shares kept one never stopped");
        releases.set(java.util.List.of());
        assertEquals(0, releases.listening(), "the first change after the views went takes their listener away");
    }

    private WeakReference<MockChatService> used() {
        MockChatService s = new MockChatService();
        Core.use(new MemoryPreferences(dir));
        // Timers of its own: the test's would hold what the list asked to run later, as a real timer does until it runs.
        app.unichat.api.WindowRoles roles = WindowViews.start(s, states, new ManualLater(), Clock.system(ZoneId.systemDefault()))
                .roles("kept");
        roles.picks().onChanged(() -> { });
        var _ = roles.picks().groups();
        roles.list().onChanged(() -> { });
        roles.timeline().onChanged(chat -> { });
        roles.bars().onChanged(() -> { });
        roles.settings().onChanged(() -> { });
        roles.look().onChanged(look -> { });
        return new WeakReference<>(s);
    }

    private WindowViews start(MockChatService svc) {
        Core.use(new MemoryPreferences(dir));
        return WindowViews.start(svc, states, later, Clock.system(ZoneId.systemDefault()));
    }
}

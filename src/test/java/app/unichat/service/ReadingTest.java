package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a window shows is read: the chat opened, the focus coming back to it, and what arrives in it while focused. */
class ReadingTest {
    /** The demo, with a message arriving said as a sync would. */
    private static final class Arriving extends OpeningService {
        void arrive(Chat c) {
            c.setUnreadCount(c.unreadCount() + 1);
            fireMessages(c.id());
        }
    }

    private final Arriving svc = new Arriving();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final Chat a = chat("!a", Network.TELEGRAM, "Ana", Instant.EPOCH);

    @BeforeEach
    void listen() {
        views.list("w").onChanged(() -> { });
        svc.put(a, chat("!b", Network.TELEGRAM, "Beto", Instant.EPOCH));
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void aChatOpenedIsRead() {
        a.setUnreadCount(2);
        place.open("!a");
        assertFalse(a.isUnread());
        assertEquals(List.of("read !a"), svc.calls("read"));
    }

    @Test
    void theChatOpenIsReadWhenItsWindowGetsTheFocus() {
        place.open("!a");
        svc.arrive(a);
        assertTrue(a.isUnread(), "without the focus it stays unread");
        place.focus(true);
        assertFalse(a.isUnread(), "the focus back on it: read");
    }

    @Test
    void whatArrivesInAChatAFocusedWindowShowsIsRead() {
        place.focus(true);
        place.open("!a");
        svc.arrive(a);
        assertFalse(a.isUnread());
    }

    @Test
    void aWindowWithoutTheFocusLeavesItUnread() {
        place.open("!a");
        WindowState other = states.of("x");
        views.list("x").onChanged(() -> { });
        other.focus(true);
        other.open("!b");
        svc.arrive(a);
        assertTrue(a.isUnread(), "the focused window shows another chat");
        place.focus(true);
        place.focus(false);
        svc.arrive(a);
        assertTrue(a.isUnread(), "the focus gone again");
    }

    @Test
    void aWindowOfAnotherSessionReadsNothingHere() {
        WindowState stranger = states.of("stranger");
        stranger.focus(true);
        stranger.open("!a");
        svc.arrive(a);
        assertTrue(a.isUnread(), "a window that never asked this session's list isn't one of its windows");
        views.list("w").onChanged(null);
        place.focus(true);
        place.open("!a");
        assertTrue(a.isUnread(), "nor one that stopped listening: nothing is followed then");
    }
}

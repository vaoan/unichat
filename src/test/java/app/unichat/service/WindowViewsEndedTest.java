package app.unichat.service;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A session's views once it ended (signed out): a page's call on its way as the session goes asks them again, and
 * nothing it asks follows the ended service or starts anything on it.
 */
class WindowViewsEndedTest {
    private final ContactsService svc = new ContactsService();
    private final ManualLater later = new ManualLater();

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void asItsSessionEndsAWindowsListBarsAndNewChatFollowNothing() {
        svc.setAccounts(new Account("wa", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED, null));
        WindowViews.start(svc, WindowStates.inMemory(), later, Clock.fixed(Instant.parse("2030-03-04T12:30:00Z"), ZoneOffset.UTC));
        WindowViews.forget(svc); // signed out: the page's call comes after
        int before = svc.listeners();
        WindowViews asked = WindowViews.of(svc);
        asked.list("w").onChanged(() -> { });
        asked.bars("w").onChanged(() -> { });
        asked.list("w").choose("newChat");
        asked.newChat("w").search("ana");
        assertEquals(before, svc.listeners(), "nothing follows the ended service");
        assertEquals(List.of(), svc.calls(), "new chat asked its bridge nothing");
    }

    /** A stopped list refuses a listener after it, as a stopped thing does. */
    @Test
    void aStoppedListHearsNothingAfter() {
        ListChanges changes = new ListChanges(svc, WindowStates.inMemory(), later, List.of());
        changes.stop();
        changes.listen("w", () -> { }, () -> true);
        assertEquals(0, svc.listeners());
    }

    /** Stopped bars too. */
    @Test
    void stoppedBarsHearNothingAfter() {
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.systemUTC());
        BarChanges bars = views.changes();
        bars.stop();
        int before = svc.listeners();
        bars.listen("w", () -> { });
        assertEquals(before, svc.listeners());
    }
}

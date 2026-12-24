package app.unichat.service;

import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static app.unichat.service.OpeningService.unread;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A chat a window shows that leaves the session leaves the place too, in the core, for every window alike. */
class OpenChatGoneTest {
    private final OpeningService svc = new OpeningService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    private final WindowState place = states.of("w");

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void aChatShownThatLeavesIsNoWindowsAnyMore() throws Exception {
        svc.put(unread("!a", Network.TELEGRAM, "Ana"));
        views.list("w").onChanged(() -> { });
        place.open("!a");
        svc.leaveChat("!a").get();
        assertNull(place.place().chatId());
    }

    @Test
    void aChatThePlaceKeepsThatHasntSyncedYetStays() {
        place.open("!later");
        views.list("w").onChanged(() -> { });
        svc.put(unread("!b", Network.TELEGRAM, "Beto")); // the session's chats change, and !later isn't among them yet
        assertEquals("!later", place.place().chatId(), "it may still come: the window opening where it was");
        svc.put(unread("!later", Network.TELEGRAM, "Luego"));
        assertEquals("!later", place.place().chatId());
    }
}

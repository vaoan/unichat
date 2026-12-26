package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The servers to add, as the core asks each network's bridge for them. */
class SpaceOffersTest {
    private final ListedService svc = new ListedService();
    private final ManualLater later = new ManualLater();
    private final SpaceOffers offers = new SpaceOffers(svc, later, new Toasts(() -> null), () -> { });

    @AfterEach
    void stopService() { svc.stop(); }

    /** The session ended: its "ask again" timers are cancelled and its bridges asked nothing more. */
    @Test
    void stoppedItKeepsNoTimerAndAsksNothingMore() {
        svc.offer(Network.DISCORD, new ChatService.GroupOffer("g1", "Juegos"));
        assertEquals(List.of(new ChatService.GroupOffer("g1", "Juegos")), offers.offers(Network.DISCORD));
        assertEquals(1, later.pending(), "asked again after a while");
        offers.stop();
        assertEquals(0, later.pending(), "the timer went with the session");
        var _ = offers.offers(Network.TELEGRAM);
        assertEquals(0, later.pending(), "nothing more is asked");
    }
}

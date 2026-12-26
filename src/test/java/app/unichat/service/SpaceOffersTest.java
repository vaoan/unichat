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
    private final SpaceOffers offers = new SpaceOffers(svc, later, new Toasts(() -> null), () -> { }, () -> true);

    @AfterEach
    void stopService() { svc.stop(); }

    /** While a list listens, the servers to add are asked again on their own: an idle window isn't told to ask. */
    @Test
    void whileAListListensTheServersAreAskedAgainByThemselves() {
        java.util.concurrent.atomic.AtomicInteger asks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean listened = new java.util.concurrent.atomic.AtomicBoolean(true);
        ListedService counting = new ListedService() {
            @Override public java.util.concurrent.CompletableFuture<List<GroupOffer>> groupOffers(Network n) {
                asks.incrementAndGet();
                return super.groupOffers(n);
            }
        };
        SpaceOffers o = new SpaceOffers(counting, later, new Toasts(() -> null), () -> { }, listened::get);
        var _ = o.offers(Network.DISCORD);
        assertEquals(1, asks.get());
        later.runDue(SpaceOffers.RECHECK_MS);
        assertEquals(2, asks.get(), "asked again, nobody asking it");
        var _ = o.offers(Network.DISCORD);
        assertEquals(2, asks.get(), "the same answer: settled, and a window's ask waits as long as any");
        later.runDue(SpaceOffers.RECHECK_MS);
        assertEquals(2, asks.get(), "the settled timer asks nothing");
        assertEquals(0, later.pending(), "no timer kept going");
        counting.offer(Network.DISCORD, new ChatService.GroupOffer("g1", "Juegos")); // a server arrived
        var _ = o.offers(Network.DISCORD);
        assertEquals(3, asks.get(), "a window's ask asks: settled isn't stale");
        later.runDue(SpaceOffers.RECHECK_MS);
        assertEquals(4, asks.get(), "a window's ask is asked again once");
        later.runDue(SpaceOffers.RECHECK_MS);
        assertEquals(4, asks.get());
        listened.set(false);
        var _ = o.offers(Network.DISCORD);
        later.runDue(SpaceOffers.RECHECK_MS);
        assertEquals(5, asks.get(), "no list listening: not asked again");
        assertEquals(0, later.pending());
        counting.stop();
    }

    /** The session ending while an answer is taken in leaves no timer behind. */
    @Test
    void stoppedWhileAnAnswerComesInItKeepsNoTimer() {
        java.util.concurrent.atomic.AtomicReference<@org.jspecify.annotations.Nullable SpaceOffers> held = new java.util.concurrent.atomic.AtomicReference<>();
        List<ChatService.GroupOffer> stopping = new java.util.AbstractList<>() { // compared once it's in: stops then
            @Override public ChatService.GroupOffer get(int i) { return new ChatService.GroupOffer("g1", "Juegos"); }
            @Override public int size() { return 1; }
            @Override public boolean equals(Object o) {
                SpaceOffers s = held.get();
                if (s != null) s.stop();
                return super.equals(o);
            }
            @Override public int hashCode() { return super.hashCode(); }
        };
        ListedService answering = new ListedService() {
            @Override public java.util.concurrent.CompletableFuture<List<GroupOffer>> groupOffers(Network n) {
                return java.util.concurrent.CompletableFuture.completedFuture(stopping);
            }
        };
        SpaceOffers o = new SpaceOffers(answering, later, new Toasts(() -> null), () -> { }, () -> true);
        held.set(o);
        var _ = o.offers(Network.DISCORD);
        assertEquals(0, later.pending(), "the session ended as the answer came: no timer waits");
        answering.stop();
    }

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

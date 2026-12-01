package app.unichat.ui.login;

import app.unichat.cloud.Computer;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.ui.login.MissingHere.Item;
import app.unichat.ui.login.MissingHere.Kind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What another computer has and this one doesn't, each with what to do about it. */
class MissingHereTest {
    private static final Instant SEEN = Instant.parse("2026-12-01T09:00:00Z");
    private static final Computer.Signed WHATSAPP = new Computer.Signed("whatsapp", "Personal", true);

    private static Computer computer(String name, Instant seen, Computer.Signed... signed) {
        return new Computer("m-" + name, name, seen, List.of(signed));
    }

    private static Account here(Network n, String label, AccountStatus status) {
        return new Account(n.protocolId() + ":" + label, n, label, status, null);
    }

    @Test
    void aDeviceNetworkOnAnotherComputerIsToLinkHere() {
        List<Item> items = MissingHere.of(List.of(computer("Escritorio", SEEN, WHATSAPP)), List.of(), List.of());
        assertEquals(List.of(new Item(Network.WHATSAPP, "Personal", Kind.LINK_HERE, null, null)), items);
    }

    @Test
    void whatsAlsoHereIsNotListed() {
        List<Computer> others = List.of(computer("Escritorio", SEEN, WHATSAPP, new Computer.Signed("signal", "+57 300", true)));
        List<Item> items = MissingHere.of(others,
                List.of(here(Network.WHATSAPP, "Personal", AccountStatus.CONNECTED), here(Network.SIGNAL, "+57 311", AccountStatus.CONNECTED)),
                List.of());
        assertEquals(List.of(new Item(Network.SIGNAL, "+57 300", Kind.LINK_HERE, null, null)), items,
                "matched by network and label: another Signal number here is not that one");
    }

    @Test
    void aCookieNetworkTheVaultSignsInIsNotMissing() {
        List<Item> items = MissingHere.of(List.of(computer("Escritorio", SEEN, new Computer.Signed("instagram", "ana", true))),
                List.of(), List.of());
        assertEquals(List.of(), items, "it signs in by itself here");
    }

    @Test
    void aSharedSessionBeingSignedInOrFailedSaysSo() {
        List<SignInOutcome> outcomes = List.of(
                new SignInOutcome(Network.X, "99", SignInOutcome.State.SIGNING_IN, null),
                new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.FAILED, "expired", "ana"),
                new SignInOutcome(Network.MESSENGER, "7", SignInOutcome.State.SIGNED_IN, null));
        assertEquals(List.of(new Item(Network.INSTAGRAM, "ana", Kind.SIGN_IN_AGAIN, null, null),
                new Item(Network.X, "99", Kind.SIGNING_IN, null, null)), MissingHere.of(List.of(), List.of(), outcomes));
    }

    @Test
    void googleMessagesElsewhereSaysWhereAndWhen() {
        Computer.Signed working = new Computer.Signed("gmessages", "+57 300", true);
        Computer laptop = computer("Portátil", SEEN, working);
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", SEEN)),
                MissingHere.of(List.of(laptop), List.of(), List.of()));
        assertEquals(List.of(), MissingHere.of(List.of(laptop), List.of(here(Network.GOOGLE_MESSAGES, "+57 300", AccountStatus.CONNECTED)),
                List.of()), "working here: nothing");
        Computer notWorking = computer("Portátil", SEEN, new Computer.Signed("gmessages", "+57 300", false));
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.LINK_HERE, null, null)),
                MissingHere.of(List.of(notWorking), List.of(), List.of()));
    }

    @Test
    void twoComputersWithTheSameNetworkListItOnce() {
        Instant later = SEEN.plusSeconds(3600);
        Computer.Signed gm = new Computer.Signed("gmessages", "+57 300", true);
        List<Computer> others = List.of(computer("Escritorio", SEEN, WHATSAPP, new Computer.Signed("gmessages", "+57 300", false)),
                computer("Portátil", later, WHATSAPP, gm));
        assertEquals(List.of(new Item(Network.WHATSAPP, "Personal", Kind.LINK_HERE, null, null),
                new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", later)),
                MissingHere.of(others, List.of(), List.of()), "where it works, not where it stopped");
    }

    @Test
    void aNetworkThatIsntOursIsSkipped() {
        assertEquals(List.of(), MissingHere.of(List.of(computer("Escritorio", SEEN, new Computer.Signed("icq", "x", true),
                new Computer.Signed("matrix", "@a:b", true))), List.of(), List.of()));
    }
}

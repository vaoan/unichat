package app.unichat.matrix;

import app.unichat.api.Computer;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.Settings;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram let in on a computer of the person's by another of theirs, each with its own (fake) bridge, through a vault
 * both read and write (in memory, as {@code cloud/Handoffs} keeps it): the ask travels, the token is accepted once and
 * renewed, each side has its deadline, a computer already signed in asks nothing, the account's password is told, and
 * every other failure is quiet and tried again later.
 */
class TelegramHandoffTest {
    private static final String DESK = "3d8c5b5a-2f3e-4e2a-9c73-8b4f9e3a4d66";
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    private static final Instant SEEN = Instant.parse("2026-12-30T09:00:00Z");
    private static final Computer DESK_WITH_TELEGRAM = new Computer(DESK, "Escritorio", SEEN, List.of(new Computer.Signed("telegram", "@ana", true)));
    private static final Computer LAPTOP_WITHOUT = new Computer(LAPTOP, "Portátil", SEEN, List.of(new Computer.Signed("whatsapp", "Casa", true)));

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-30T10:00:00Z"));
    private final InstantSource clock = new InstantSource() {
        @Override public Instant instant() { return now.get(); }
    };
    /** The vault both computers ask through: each one's ask by its machine. */
    private final Map<String, HandoffRequest> vault = new ConcurrentHashMap<>();
    private final List<AutoCloseable> closing = new ArrayList<>();
    private @Nullable String offWas;

    /** One computer: its bridge, its passes, and what it said. */
    private final class Side {
        final FakeTelegramBridge bridge = new FakeTelegramBridge();
        final List<SignInOutcome> lines = new CopyOnWriteArrayList<>();
        final List<SignInOutcome> ended = new CopyOnWriteArrayList<>();
        final List<String> letIn = new CopyOnWriteArrayList<>();
        final AtomicInteger prepared = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean bridgeStarts = true;
        volatile boolean vaultOpen = true;
        final TelegramHandoff handoff;

        Side(String machine, String name, List<Computer> others) throws IOException {
            closing.add(bridge);
            TelegramAsk.Lines shown = new TelegramAsk.Lines() {
                @Override public void tell(SignInOutcome o) {
                    lines.removeIf(l -> l.account().equals(o.account()));
                    lines.add(o);
                }

                @Override public void untell(Network n, String account) { lines.removeIf(l -> l.account().equals(account)); }
            };
            handoff = new TelegramHandoff(n -> n == Network.TELEGRAM ? bridge.api() : null, n -> {
                prepared.incrementAndGet();
                if (!bridgeStarts) throw new IOException("Telegram's keys are missing");
            }, new TelegramAsk(shown, clock), new TelegramAccept(clock), (wait, pass) -> { });
            handoff.use(new Handover(box(machine, name), () -> others, ended::add, letIn::add));
        }

        HandoffBox box(String machine, String name) {
            return new HandoffBox() {
                @Override public void post(HandoffRequest ask) throws IOException {
                    open();
                    vault.put(machine, ask.from(machine, name));
                }

                @Override public void withdraw() throws IOException {
                    open();
                    vault.remove(machine);
                }

                @Override public List<HandoffRequest> addressedHere() throws IOException {
                    open();
                    reads.incrementAndGet();
                    return vault.values().stream().filter(r -> r.to().equals(machine) && now.get().isBefore(r.until())).toList();
                }

                private void open() throws IOException {
                    if (!vaultOpen) throw new IOException("The vault isn't open here");
                }
            };
        }

        Duration pass() {
            try {
                return handoff.pass();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        long requests(String path) {
            return bridge.requests.stream().filter(r -> r.contains(path)).count();
        }
    }

    @BeforeEach
    void off() {
        offWas = Settings.get().getString(TelegramHandoff.OFF);
        Settings.get().set(TelegramHandoff.OFF, null);
    }

    @AfterEach
    void close() throws Exception {
        for (AutoCloseable c : closing) c.close(); // NOPMD: CloseResource, each bridge closed here, after its test
        Settings.get().set(TelegramHandoff.OFF, offWas);
    }

    /** The laptop, without Telegram, and the desk, with it: each wait of the laptop's QR login is a turn of the desk's. */
    private Side[] laptopAndDesk() throws IOException {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        laptop.bridge.taken = desk.bridge.accepted::contains;
        laptop.bridge.onWait = desk::pass;
        return new Side[] {laptop, desk};
    }

    @Test
    void theAskTravelsAndTheComputerWithTelegramLetsTheOtherIn() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        Side desk = both[1];
        assertEquals(TelegramHandoff.EVERY, laptop.pass());
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "the token the laptop's bridge showed, once");
        assertTrue(desk.bridge.requests.stream().anyMatch(r -> r.startsWith("POST /v3/telegram/accept_login_token")), desk.bridge.requests.toString());
        assertEquals(List.of("Portátil"), desk.letIn, "the desk says whom it let in");
        assertEquals(SignInTexts.letIn("Portátil"), SignInTexts.letIn(desk.letIn.get(0)));
        SignInOutcome done = laptop.ended.get(0);
        assertEquals(State.SIGNED_IN, done.state());
        assertEquals("Ana", done.shown(), "named as the bridge calls it");
        assertEquals("Escritorio", done.from());
        assertEquals(List.of(done), laptop.lines);
        assertTrue(vault.isEmpty(), "the ask is taken back");
        assertEquals(1, laptop.prepared.get(), "the bridge readied before asking");
        assertEquals(TelegramHandoff.EVERY, desk.pass(), "nothing open: quiet again");
    }

    @Test
    void whileAskingItsLineSaysFromWhichComputer() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        List<SignInOutcome> seen = new CopyOnWriteArrayList<>();
        laptop.bridge.onWait = () -> {
            seen.addAll(laptop.lines);
            both[1].pass();
        };
        laptop.pass();
        SignInOutcome asking = seen.get(0);
        assertEquals(State.SIGNING_IN, asking.state());
        assertEquals("Escritorio", asking.from());
        assertEquals("@ana", asking.account(), "the account as the desk's file names it");
        assertEquals("Iniciando sesión desde Escritorio…", SignInTexts.state(asking));
    }

    @Test
    void aRenewedTokenIsAcceptedWhenTheFirstExpiredAndNoTokenTwice() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        Side desk = both[1];
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(410, "{\"errcode\":\"FI.MAU.TELEGRAM.TOKEN_EXPIRED\",\"error\":\"Login token expired\"}");
        AtomicInteger waits = new AtomicInteger();
        laptop.bridge.onWait = () -> {
            if (waits.incrementAndGet() == 2) desk.bridge.acceptAnswer = null;
            desk.pass();
            desk.pass(); // the same token read again: never tried twice
            now.set(now.get().plusSeconds(27));
        };
        laptop.pass();
        assertEquals(List.of(FakeTelegramBridge.token(2)), desk.bridge.accepted, "the renewed one");
        assertEquals(2, desk.requests("/v3/telegram/accept_login_token"), "each token once");
        assertEquals(State.SIGNED_IN, laptop.ended.get(0).state());
        assertEquals(1, desk.letIn.size(), "told once");
    }

    @Test
    void aTokenPastItsLifeIsNeverAccepted() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        Side desk = both[1];
        AtomicInteger waits = new AtomicInteger();
        laptop.bridge.onWait = () -> {
            if (waits.incrementAndGet() == 1) now.set(now.get().plus(TelegramAsk.TOKEN_LIFE)); // read too late: gone
            desk.pass();
        };
        laptop.pass();
        assertEquals(List.of(FakeTelegramBridge.token(2)), desk.bridge.accepted);
    }

    @Test
    void anAskNobodyAnswersEndsQuietlyAtItsDeadlineAndIsAskedAgainLater() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27));
        laptop.pass();
        assertTrue(laptop.lines.isEmpty(), "no line stays");
        assertTrue(laptop.ended.isEmpty(), "nothing told");
        assertTrue(vault.isEmpty(), "taken back");
        assertEquals(1, laptop.requests("/v3/login/cancel/Q1"), "the bridge's QR login cancelled");
        int shown = laptop.bridge.shown();
        assertTrue(shown >= 10 && shown <= 13, "a token every ~27 s for 5 minutes: " + shown);
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/login/start/qr"), "a minute's wait first");
        now.set(now.get().plus(Retry.FIRST));
        laptop.pass();
        assertEquals(2, laptop.requests("/v3/login/start/qr"), "asked again");
    }

    @Test
    void theComputerAskedFollowsAnAskOnlyUntilItsOwnDeadline() throws Exception {
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(502, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"no\"}");
        String id = "5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b";
        Instant far = now.get().plus(Duration.ofHours(1));
        vault.put(LAPTOP, new HandoffRequest(id, LAPTOP, "Portátil", "telegram", DESK, FakeTelegramBridge.token(1), far, far));
        assertEquals(TelegramAccept.POLL, desk.pass(), "open: the next look within seconds");
        now.set(now.get().plus(TelegramAccept.AT_MOST));
        vault.put(LAPTOP, new HandoffRequest(id, LAPTOP, "Portátil", "telegram", DESK, FakeTelegramBridge.token(2), far, far));
        assertEquals(TelegramHandoff.EVERY, desk.pass(), "its time is over: quiet");
        assertEquals(1, desk.requests("/v3/telegram/accept_login_token"), "never a token after");
        assertTrue(desk.letIn.isEmpty(), "a refusal is quiet");
    }

    @Test
    void aComputerWithTelegramAsksNothingAndOneWithoutItLetsNothingIn() throws Exception {
        Side desk = new Side(DESK, "Escritorio", List.of(DESK_WITH_TELEGRAM));
        desk.bridge.signedIn = true;
        desk.pass();
        assertEquals(0, desk.requests("/v3/login/start"), "signed in here: no ask");
        assertEquals(0, desk.reads.get(), "every other computer has it: the vault isn't read for asks");
        Side laptop = new Side(LAPTOP, "Portátil", List.of(LAPTOP_WITHOUT));
        Instant far = now.get().plus(Duration.ofHours(1));
        vault.put(DESK, new HandoffRequest("5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b", DESK, "Escritorio", "telegram", LAPTOP,
                FakeTelegramBridge.token(1), far, far));
        laptop.pass();
        assertEquals(0, laptop.requests("/v3/telegram/accept_login_token"), "nothing to accept with");
        assertEquals(0, laptop.requests("/v3/login/start"), "no other computer has Telegram: nothing to ask");
        assertEquals(0, laptop.prepared.get(), "and no bridge readied for nothing");
    }

    @Test
    void theAccountsPasswordIsToldAndNotAskedAgain() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        laptop.bridge.after = FakeTelegramBridge.After.PASSWORD;
        laptop.pass();
        SignInOutcome told = laptop.ended.get(0);
        assertEquals(State.FAILED, told.state());
        assertEquals(SignInTexts.needsTelegramPassword(), told.why());
        assertEquals(List.of(told), laptop.lines, "its line offers signing in again by hand");
        assertEquals(1, laptop.requests("/v3/login/cancel/Q1"));
        assertTrue(vault.isEmpty());
        now.set(now.get().plus(Duration.ofHours(2)));
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/login/start/qr"), "the person signs in here by hand: never asked again");
    }

    @Test
    void aBridgeThatDoesntStartOrAVaultNotOpenIsQuietAndTriedAgainLater() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridgeStarts = false;
        laptop.pass();
        laptop.pass();
        assertEquals(1, laptop.prepared.get(), "after a wait");
        assertTrue(laptop.lines.isEmpty() && laptop.ended.isEmpty());
        laptop.bridgeStarts = true;
        laptop.vaultOpen = false;
        now.set(now.get().plus(Retry.FIRST));
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/login/start/qr"));
        assertEquals(1, laptop.requests("/v3/login/cancel/Q1"), "nowhere to ask: its login cancelled");
        assertTrue(laptop.lines.isEmpty() && laptop.ended.isEmpty(), "quiet");
        laptop.vaultOpen = true;
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27)); // nobody answers: it ends at its deadline
        now.set(now.get().plus(Duration.ofMinutes(2)));
        laptop.pass();
        assertEquals(2, laptop.requests("/v3/login/start/qr"), "tried again");
    }

    @Test
    void aBridgeWithoutAQrLoginAsksNothingAndLooksAgainLater() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.qr = false;
        laptop.pass();
        laptop.pass();
        assertEquals(0, laptop.requests("/v3/login/start"));
        assertEquals(1, laptop.requests("/v3/login/flows"), "after a wait");
        assertTrue(vault.isEmpty() && laptop.lines.isEmpty() && laptop.ended.isEmpty());
    }

    @Test
    void aBridgeWithoutThePatchRefusesQuietlyOnce() throws Exception {
        Side[] both = laptopAndDesk();
        Side desk = both[1];
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(404, "{\"errcode\":\"M_UNRECOGNIZED\",\"error\":\"Unrecognized endpoint\"}");
        both[0].bridge.onWait = () -> {
            desk.pass();
            now.set(now.get().plusSeconds(27));
        };
        both[0].pass();
        assertEquals(1, desk.requests("/v3/telegram/accept_login_token"), "the ask isn't followed any more");
        assertTrue(desk.letIn.isEmpty());
        assertTrue(both[0].ended.isEmpty(), "quiet on both sides");
    }

    @Test
    void anAskWhoseTokenIsntOneIsNeverAccepted() throws Exception {
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        Instant far = now.get().plus(Duration.ofHours(1));
        vault.put(LAPTOP, new HandoffRequest("5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b", LAPTOP, "Portátil", "telegram", DESK,
                "https://example.com/?token=AAECAwQFBgcICQoL00000001", far, far));
        desk.pass();
        assertEquals(0, desk.requests("/v3/telegram/accept_login_token"));
    }

    @Test
    void signedOutHereByThePersonItNeverAsksUntilSignedInByHand() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        TelegramHandoff.signedOutHere();
        laptop.pass();
        assertEquals(0, laptop.prepared.get());
        laptop.bridge.signedIn = true;
        laptop.pass();
        assertFalse(Settings.get().getBool(TelegramHandoff.OFF, false), "signed in here again: the next sign-out decides again");
    }
}

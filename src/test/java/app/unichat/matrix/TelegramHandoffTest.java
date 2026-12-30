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
    private static final Computer DESK_WITH_TELEGRAM = new Computer(DESK, "Escritorio", SEEN, List.of(new Computer.Signed("telegram", "@ana", true, "777")));
    private static final Computer LAPTOP_WITHOUT = new Computer(LAPTOP, "Portátil", SEEN, List.of(new Computer.Signed("whatsapp", "Casa", true)));

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-30T10:00:00Z"));
    private final InstantSource clock = new InstantSource() {
        @Override public Instant instant() { return now.get(); }
    };
    /** The vault both computers ask through: each one's ask by its machine. */
    private final Map<String, HandoffRequest> vault = new ConcurrentHashMap<>();
    private final List<AutoCloseable> closing = new ArrayList<>();
    private @Nullable String offWas;

    @FunctionalInterface
    interface Posting {
        void run() throws IOException;
    }

    /** One computer: its bridge, its passes, and what it said. */
    private final class Side {
        final FakeTelegramBridge bridge = new FakeTelegramBridge();
        final List<SignInOutcome> lines = new CopyOnWriteArrayList<>();
        final List<SignInOutcome> ended = new CopyOnWriteArrayList<>();
        final List<String> told = new CopyOnWriteArrayList<>();
        final AtomicInteger prepared = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean bridgeStarts = true;
        volatile boolean vaultOpen = true;
        final TelegramHandoff handoff;
        /** When each pass asked for the next, and the pass itself. */
        final List<Duration> waits = new CopyOnWriteArrayList<>();
        final List<Runnable> passes = new CopyOnWriteArrayList<>();
        /** Runs as each ask goes up, before it's in the vault. */
        volatile Posting onPost = () -> { };

        Side(String machine, String name, List<Computer> others) throws IOException {
            this(machine, name, others, Duration.ZERO);
        }

        /** {@code behind}: how far this computer's clock is behind the other's. */
        Side(String machine, String name, List<Computer> others, Duration behind) throws IOException {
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
            }, new TelegramAsk(shown, () -> now.get().minus(behind)), new TelegramAccept(clock), (wait, pass) -> {
                waits.add(wait);
                passes.add(pass);
            });
            handoff.use(new Handover(box(machine, name), () -> others, ended::add, told::add));
        }

        HandoffBox box(String machine, String name) {
            return new HandoffBox() {
                @Override public void post(HandoffRequest ask) throws IOException {
                    open();
                    onPost.run();
                    vault.put(machine, ask.from(machine, name));
                }

                @Override public void withdraw() throws IOException {
                    open();
                    vault.remove(machine);
                }

                @Override public boolean anyAsked() throws IOException {
                    open();
                    return vault.keySet().stream().anyMatch(m -> !m.equals(machine));
                }

                @Override public List<HandoffRequest> addressedHere() throws IOException {
                    open();
                    reads.incrementAndGet();
                    return vault.values().stream().filter(r -> r.to().equals(machine) && now.get().isBefore(r.until())).toList();
                }

                private void open() throws IOException {
                    // As Handoffs waits for its vault job: an interrupted thread's call fails at once.
                    if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Interrupted");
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
        laptop.bridge.onWait = turnOf(desk);
        return new Side[] {laptop, desk};
    }

    /** A wait of the asking computer's QR login: the other's turn, then a token's life goes by (none is answered forever). */
    private Runnable turnOf(Side other) {
        return () -> {
            other.pass();
            now.set(now.get().plusSeconds(27));
        };
    }

    @Test
    void theAskTravelsAndTheComputerWithTelegramLetsTheOtherIn() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        Side desk = both[1];
        assertEquals(TelegramHandoff.EVERY, laptop.pass());
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "the token the laptop's bridge showed, once");
        assertTrue(desk.bridge.requests.stream().anyMatch(r -> r.startsWith("POST /v3/telegram/accept_login_token")), desk.bridge.requests.toString());
        assertEquals(List.of(SignInTexts.letIn("Portátil", "Colombia", false)), desk.told,
                "the desk says whom it let in, and where Telegram places it (never the device's own words)");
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
        assertEquals(1, desk.told.size(), "told once");
    }

    @Test
    void anAskingComputerWhoseClockIsBehindIsStillLetIn() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM), Duration.ofMinutes(2));
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        laptop.bridge.taken = desk.bridge.accepted::contains;
        laptop.bridge.onWait = turnOf(desk);
        laptop.pass();
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "a token is timed by the computer reading it");
        assertEquals(State.SIGNED_IN, laptop.ended.get(0).state());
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
        vault.put(LAPTOP, new HandoffRequest(id, LAPTOP, "Portátil", "telegram", DESK, FakeTelegramBridge.token(1), far));
        assertEquals(TelegramAccept.POLL, desk.pass(), "open: the next look within seconds");
        now.set(now.get().plus(TelegramAccept.AT_MOST));
        vault.put(LAPTOP, new HandoffRequest(id, LAPTOP, "Portátil", "telegram", DESK, FakeTelegramBridge.token(2), far));
        assertEquals(TelegramHandoff.EVERY, desk.pass(), "its time is over: quiet");
        assertEquals(1, desk.requests("/v3/telegram/accept_login_token"), "never a token after");
        assertTrue(desk.told.isEmpty(), "a refusal is quiet");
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
                FakeTelegramBridge.token(1), far));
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
        assertTrue(desk.told.isEmpty());
        assertTrue(both[0].ended.isEmpty(), "quiet on both sides");
    }

    @Test
    void anAskWhoseTokenIsntOneIsNeverAccepted() throws Exception {
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        Instant far = now.get().plus(Duration.ofHours(1));
        vault.put(LAPTOP, new HandoffRequest("5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b", LAPTOP, "Portátil", "telegram", DESK,
                "https://example.com/?token=AAECAwQFBgcICQoL00000001", far));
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

    private static final String THIRD = "4e9d6c6b-3a4f-4f3b-8d84-9c5a0f4b5e77";
    private static final String FOURTH = "5fae7d7c-4b50-4a4c-9e95-ad6b1a5c6f88";
    private static final String FIFTH = "6abf8e8d-5c61-4b5d-8fa6-be7c2b6d7a99";
    private static final String ASK_ID = "5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b";

    /** An ask of {@code machine}'s for the desk, as the vault names it, open for an hour. */
    private HandoffRequest askOf(String machine, String id, int token) {
        return new HandoffRequest(id, machine, "Portátil", "telegram", DESK, FakeTelegramBridge.token(token), now.get().plus(Duration.ofHours(1)));
    }

    private Side desk(List<Computer> others) throws IOException {
        Side desk = new Side(DESK, "Escritorio", others);
        desk.bridge.signedIn = true;
        return desk;
    }

    @Test
    void aComputerWithNothingSignedInAndSoNoFileOfItsOwnIsLetIn() throws Exception {
        Side[] both = laptopAndDesk();
        Side desk = new Side(DESK, "Escritorio", List.of()); // the laptop wrote no file: nothing signed in there
        desk.bridge.signedIn = true;
        both[0].bridge.taken = desk.bridge.accepted::contains;
        both[0].bridge.onWait = turnOf(desk);
        both[0].pass();
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "an ask in the vault is reason enough to read it");
        assertEquals(State.SIGNED_IN, both[0].ended.get(0).state());
    }

    @Test
    void withItsPasswordStillAskedTheComputerThatLetItInSaysSo() throws Exception {
        Side[] both = laptopAndDesk();
        both[0].bridge.after = FakeTelegramBridge.After.PASSWORD;
        both[1].bridge.passwordPending = true;
        both[0].pass();
        assertEquals(List.of(SignInTexts.letIn("Portátil", "Colombia", true)), both[1].told, "never a plain \"signed in\"");
        assertTrue(both[1].told.get(0).contains("contraseña"), both[1].told.get(0));
    }

    @Test
    void thisDeviceEndedFromTelegramsOwnListIsNeverAskedInAgain() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.signedIn = true;
        laptop.bridge.loggedOut = true; // its login stays, signed out: ended from the phone
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27)); // were it asked, nobody would answer
        laptop.pass();
        assertTrue(Settings.get().getBool(TelegramHandoff.OFF, false), "the person's choice");
        laptop.bridge.signedIn = false;
        now.set(now.get().plus(Duration.ofHours(2)));
        laptop.pass();
        assertEquals(0, laptop.requests("/v3/login/start"), "never asked in again until signed in by hand");
    }

    @Test
    void aPassWritesNoSettingWhenNothingChanged() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        List<String> heard = new CopyOnWriteArrayList<>();
        java.util.function.Consumer<@Nullable String> listener = heard::add;
        Settings.get().addListener(listener);
        try {
            desk.pass();
            desk.pass();
        } finally {
            Settings.get().removeListener(listener);
        }
        assertEquals(List.of(), heard, "no file written, no listener told, every minute");
    }

    @Test
    void theSessionEndingMidAskLeavesNoTokenToAccept() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        java.util.concurrent.CountDownLatch posted = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        laptop.bridge.onWait = () -> {
            posted.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        Thread pass = new Thread(laptop::pass); // its HTTP call interrupted, or the next vault call: either ends it
        pass.start();
        posted.await();
        assertEquals(1, vault.size(), "its ask is up");
        pass.interrupt(); // the session ends (SharedSignIn.stop: the timer's shutdownNow)
        release.countDown();
        pass.join(); // lesson-ok: test-future-join (a thread)
        assertTrue(vault.isEmpty(), "taken back, its interrupt held off for it");
        assertEquals(1, laptop.requests("/v3/login/cancel/Q1"), "and its login cancelled after");
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        desk.pass();
        assertTrue(desk.bridge.accepted.isEmpty());
    }

    @Test
    void theSessionEndingAsAnAskGoesUpLeavesNoTokenToAccept() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27));
        java.util.concurrent.CountDownLatch posting = new java.util.concurrent.CountDownLatch(1);
        AtomicInteger posts = new AtomicInteger();
        laptop.onPost = () -> {
            if (posts.incrementAndGet() < 2) return;
            posting.countDown();
            try {
                new java.util.concurrent.CountDownLatch(1).await(); // the vault's answer, until the session ends
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // as Handoffs gives it: the thread's interrupt kept
                java.io.InterruptedIOException stopped = new java.io.InterruptedIOException("Interrupted");
                stopped.initCause(e);
                throw stopped;
            }
        };
        Thread pass = new Thread(laptop::pass);
        pass.start();
        posting.await();
        assertEquals(1, vault.size(), "the first token is up");
        pass.interrupt();
        pass.join(); // lesson-ok: test-future-join (a thread)
        assertTrue(vault.isEmpty(), "taken back, its interrupt held off for it");
        assertEquals(1, laptop.requests("/v3/login/cancel/Q1"), "and its login cancelled after");
    }

    @Test
    void aComputerWhoseFileSaysItHasTelegramIsNeverLetIn() throws Exception {
        Computer laptopWithIt = new Computer(LAPTOP, "Portátil", SEEN, List.of(new Computer.Signed("telegram", "@ana", true, "777")));
        Side desk = desk(List.of(laptopWithIt));
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        desk.pass();
        assertEquals(0, desk.requests("/v3/telegram/accept_login_token"), "it needs no one: an ask under its name isn't its");
    }

    @Test
    void aComputerLetInIsntAgainTodayAndNoMoreThanThreeADayAreLetIn() throws Exception {
        Side desk = desk(List.of());
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        desk.pass();
        vault.put(LAPTOP, askOf(LAPTOP, "6f2a1b3c-4d5e-4f60-9b0c-1d2e3f4a5b6c", 2));
        desk.pass();
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "one computer once a day");
        vault.clear();
        vault.put(THIRD, askOf(THIRD, "7a3b2c4d-5e6f-4071-8c1d-2e3f4a5b6c7d", 3));
        vault.put(FOURTH, askOf(FOURTH, "8b4c3d5e-6f70-4182-9d2e-3f4a5b6c7d8e", 4));
        vault.put(FIFTH, askOf(FIFTH, "9c5d4e6f-7081-4293-8e3f-4a5b6c7d8e9f", 5));
        desk.pass();
        desk.pass();
        assertEquals(3, desk.bridge.accepted.size(), "three a day: " + desk.bridge.accepted);
        assertEquals(1, desk.told.stream().filter(t -> t.equals(SignInTexts.letInCapped(TelegramAccept.A_DAY))).count(),
                "past them, told once and nothing more: " + desk.told);
        now.set(now.get().plus(TelegramAccept.DAY));
        vault.clear();
        vault.put(LAPTOP, askOf(LAPTOP, "0d6e5f70-8192-4304-9f4a-5b6c7d8e9fa0", 6));
        desk.pass();
        assertEquals(4, desk.bridge.accepted.size(), "the next day");
    }

    @Test
    void letIntoAnotherAccountThanTheOtherComputersItIsSignedOutAtOnceAndTold() throws Exception {
        Side[] both = laptopAndDesk();
        Side laptop = both[0];
        laptop.bridge.account = "999"; // someone who read the vault took the token first with their own Telegram
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/logout/999"), "signed out at once");
        assertFalse(laptop.bridge.signedIn);
        SignInOutcome told = laptop.ended.get(0);
        assertEquals(State.FAILED, told.state());
        assertEquals(SignInTexts.telegramOtherAccount("Escritorio"), told.why());
        now.set(now.get().plus(Duration.ofHours(2)));
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/login/start/qr"), "signed in here by hand from now on");
    }

    @Test
    void anAskMissingFromOneReadIsStillFollowed() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(410, "{\"errcode\":\"FI.MAU.TELEGRAM.TOKEN_EXPIRED\",\"error\":\"gone\"}");
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        assertEquals(TelegramAccept.POLL, desk.pass());
        HandoffRequest was = vault.remove(LAPTOP); // its file being written as it's read
        vault.put(THIRD, new HandoffRequest("8b4c3d5e-6f70-4182-9d2e-3f4a5b6c7d8e", THIRD, "Otro", "telegram", LAPTOP, FakeTelegramBridge.token(8),
                now.get().plus(Duration.ofHours(1)))); // someone else's ask: the vault isn't empty, this one's missing
        assertEquals(TelegramAccept.POLL, desk.pass(), "missed once: still followed");
        vault.remove(THIRD);
        desk.bridge.acceptAnswer = null;
        vault.put(LAPTOP, askOf(LAPTOP, was.id(), 2));
        desk.pass();
        assertEquals(List.of(FakeTelegramBridge.token(2)), desk.bridge.accepted);
    }

    @Test
    void theFirstPassComesAtOnceAndEachSaysWhenTheNextComes() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        assertEquals(List.of(Duration.ZERO), desk.waits, "the first at once");
        desk.handoff.use(new Handover(HandoffBox.NONE, List::of, o -> { }, t -> { }));
        assertEquals(1, desk.passes.size(), "handed over again: no second chain of passes");
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(410, "{\"errcode\":\"FI.MAU.TELEGRAM.TOKEN_EXPIRED\",\"error\":\"gone\"}");
        desk.handoff.use(new Handover(desk.box(DESK, "Escritorio"), () -> List.of(LAPTOP_WITHOUT), o -> { }, desk.told::add));
        desk.passes.get(0).run();
        assertEquals(List.of(Duration.ZERO, TelegramAccept.POLL), desk.waits, "an ask open: the next within seconds");
        vault.clear();
        now.set(now.get().plus(TelegramAccept.MISSED));
        desk.passes.get(1).run();
        assertEquals(TelegramHandoff.EVERY, desk.waits.get(2), "nothing open: a minute");
        Thread.currentThread().interrupt();
        try {
            desk.bridge.signedIn = false; // an interrupted pass: the session ended
            desk.passes.get(2).run();
        } finally {
            boolean was = Thread.interrupted();
            assertEquals(3, desk.waits.size(), "the session ended: no next pass (" + was + ")");
        }
    }
}

package app.unichat.matrix;

import app.unichat.api.Computer;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.Settings;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram let in on a computer of the person's by another of theirs, each with its own (fake) bridge, through a vault
 * both read and write (in memory, as {@code cloud/Handoffs} keeps it): the ask travels, the token is accepted once and
 * renewed, each side has its deadline, a computer already signed in asks nothing, the account's password is asked of the
 * person or sent from the vault, and every other failure says why and is tried again later.
 */
class TelegramHandoffTest extends TelegramHandoffFixture {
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
    void anAskNobodyAnswersEndsAtItsDeadlineSayingWhyAndIsAskedAgainLater() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27));
        laptop.pass();
        SignInOutcome told = laptop.ended.get(0);
        assertEquals(State.FAILED, told.state());
        assertEquals(SignInTexts.telegramNoAnswer("Escritorio"), told.why(), "says why, as a notice too");
        assertEquals(List.of(told), laptop.lines, "its line says so");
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
    void aBridgeThatDoesntStartIsQuietAndAVaultNotOpenSaysWhyBothTriedAgainLater() throws Exception {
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
        assertEquals(SignInTexts.telegramVaultDidntAnswer("Escritorio"), laptop.ended.get(0).why(), "says why");
        laptop.vaultOpen = true;
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27)); // nobody answers: it ends at its deadline
        now.set(now.get().plus(Duration.ofMinutes(2)));
        laptop.pass();
        assertEquals(2, laptop.requests("/v3/login/start/qr"), "tried again");
    }

    @Test
    void theBridgeStoppingMidAskSaysWhyAndIsAskedAgainLater() throws Exception {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        laptop.bridge.onWait = () -> laptop.bridge.running = false; // restarted by the watchdog as it waited
        laptop.pass();
        assertEquals(SignInTexts.telegramBridgeStopped("Escritorio"), laptop.ended.get(0).why());
        assertTrue(vault.isEmpty(), "taken back");
        laptop.bridge.running = true;
        laptop.bridge.onWait = () -> now.set(now.get().plusSeconds(27));
        now.set(now.get().plus(Retry.FIRST));
        laptop.pass();
        assertEquals(2, laptop.requests("/v3/login/start/qr"), "asked again after the wait");
    }

    /**
     * A vault busy with a round or not open yet is "nothing now": no line in the log, looked at next pass. Only a real
     * failure is said, once a spell (the person's Mac said "the vault didn't answer" 6 or 7 times a session, 2026-12-31).
     */
    @Test
    void aVaultNotThereNowIsQuietAndOnlyAFailureIsLoggedOnce() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        java.io.PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream captured = new java.io.PrintStream(err, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(captured);
            desk.vaultTrouble = new HandoffBox.Busy();
            desk.pass();
            desk.pass();
            desk.vaultTrouble = null;
            desk.vaultOpen = false;
            desk.pass();
            desk.vaultOpen = true;
            String quiet = err.toString(java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(quiet.contains("the vault didn't answer"), "busy or not open is no failure: " + quiet);
            desk.vaultTrouble = new java.io.IOException("Connection reset");
            desk.pass();
            desk.pass();
            desk.vaultTrouble = null;
            desk.pass();
        } finally {
            System.setErr(was);
        }
        String said = err.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(1, said.split("the vault didn't answer", -1).length - 1, "a failure, once for its spell: " + said);
    }

    @Test
    void aBridgeRestartingWhileAnAskIsOpenIsLookedAtAgainWithinSeconds() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        desk.bridge.running = false; // the watchdog restarting it (the person's Mac: 5 disconnections in 10 min)
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        assertEquals(TelegramAccept.POLL, desk.pass(), "an ask is open here: soon again, not in a minute");
        assertEquals(0, desk.requests("/v3/login/start"), "it never asks to be let in itself meanwhile");
        desk.bridge.running = true;
        desk.pass();
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted);
    }

    @Test
    void aTokenTheBridgeCouldntTakeForItsOwnTroubleIsTriedAgain() throws Exception {
        Side desk = desk(List.of(LAPTOP_WITHOUT));
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(502, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"restarting\"}");
        vault.put(LAPTOP, askOf(LAPTOP, ASK_ID, 1));
        desk.pass();
        desk.bridge.acceptAnswer = null;
        desk.pass();
        assertEquals(List.of(FakeTelegramBridge.token(1)), desk.bridge.accepted, "the same token, once the bridge is back");
        desk.bridge.acceptAnswer = new FakeTelegramBridge.Answer(410, "{\"errcode\":\"FI.MAU.TELEGRAM.TOKEN_EXPIRED\",\"error\":\"gone\"}");
        vault.put(THIRD, new HandoffRequest("8b4c3d5e-6f70-4182-9d2e-3f4a5b6c7d8e", THIRD, "Otro", "telegram", DESK, FakeTelegramBridge.token(9),
                now.get().plus(Duration.ofHours(1))));
        desk.pass();
        desk.pass();
        assertEquals(1, desk.bridge.requests.stream().filter(r -> r.contains("accept_login_token") && r.contains("00000009")).count(),
                "a token Telegram refused isn't tried twice");
    }

    @Test
    void bothSidesLogEachStepAndNeverAToken() throws Exception {
        java.io.PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream captured = new java.io.PrintStream(err, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(captured);
            laptopAndDesk()[0].pass();
        } finally {
            System.setErr(was);
        }
        String log = err.toString(java.nio.charset.StandardCharsets.UTF_8);
        for (String step : List.of("asking Escritorio", "first login code is in the vault", "ask from Portátil read", "accepted the login of Portátil",
                "Escritorio let this computer in")) {
            assertTrue(log.contains(step), step + " in: " + log);
        }
        assertFalse(log.contains("AAECAwQFBgcICQoL"), "never a token: " + log);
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
        assertTrue(desk.told.isEmpty(), "the desk says nothing: it's logged once");
        assertEquals(SignInTexts.telegramNoAnswer("Escritorio"), both[0].ended.get(0).why(), "the laptop says why it wasn't let in");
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

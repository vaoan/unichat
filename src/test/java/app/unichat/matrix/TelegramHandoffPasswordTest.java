package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.KeptSecrets;
import app.unichat.settings.KeptSecrets.Kind;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An account with Telegram's two-step password, let in from another computer (2026-12-30, the person's Windows PC: the
 * desk accepted the token, Telegram asked for the password, and the hand-over ended failed with no reason and no
 * notice). Its login is left at that step for the person, never cancelled; the password kept in the vault (once typed
 * and taken) is sent by itself, and only when Telegram asks for it; one Telegram refuses is marked refused and never
 * sent again; the bridge's own trouble forgets nothing; and the password reaches no log, no line and no notice.
 */
class TelegramHandoffPasswordTest extends TelegramHandoffFixture {
    private static final String KEY = "password.telegram.777";

    @org.junit.jupiter.api.BeforeEach
    void vaultHeld() {
        Settings.get().set(KeptSecrets.VAULT_HELD, "v1");
    }

    @AfterEach
    void forget() {
        Settings.get().set(KeptSecrets.VAULT_HELD, null);
        Settings.get().set(KEY, null);
        Settings.get().set(app.unichat.support.SharedSession.REFUSED_PINS, null);
    }

    /** A made-up password, built at run time. */
    private static String password() {
        return String.join("-", "tg", "pass", "4821", "ñ") + " x";
    }

    private static long passwordsSent(Side s) {
        return s.bridge.requests.stream().filter(r -> r.contains("login.password") && r.contains("/user_input")).count();
    }

    private Side laptopWithPassword() throws java.io.IOException {
        Side laptop = laptopAndDesk()[0];
        laptop.bridge.after = FakeTelegramBridge.After.PASSWORD;
        laptop.bridge.password = password();
        return laptop;
    }

    @Test
    void withNoKeptPasswordThePersonIsAskedAtThatSameStep() throws Exception {
        Side laptop = laptopWithPassword();
        laptop.pass();
        SignInOutcome told = laptop.ended.get(0);
        assertEquals(State.NEEDS_PASSWORD, told.state(), "waits for the person's password, as X's line waits for its PIN");
        assertEquals(SignInTexts.needsTelegramPassword(), told.why(), "says why, as a notice too");
        assertEquals(List.of(told), laptop.lines, "its line offers signing in again, at the password");
        BridgeSignIn.Step left = laptop.pending.get();
        assertNotNull(left, "the login is left at Telegram's password step for the person");
        assertEquals(FakeTelegramBridge.PASSWORD_STEP, left.stepId());
        assertEquals(0, laptop.requests("/v3/login/cancel/Q1"), "never cancelled: only the password is left to type");
        assertEquals(0, passwordsSent(laptop));
        assertTrue(vault.isEmpty());
        now.set(now.get().plus(Duration.ofHours(2)));
        laptop.pass();
        assertEquals(1, laptop.requests("/v3/login/start/qr"), "not asked again: the person finishes it");
    }

    @Test
    void aKeptPasswordIsSentByItselfWhenTelegramAsksForIt() throws Exception {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), now.get());
        Side laptop = laptopWithPassword();
        laptop.pass();
        assertEquals(1, passwordsSent(laptop));
        assertEquals(State.SIGNED_IN, laptop.ended.get(0).state());
        assertNull(laptop.pending.get(), "nothing left for the person");
    }

    @Test
    void aKeptPasswordIsNeverSentWhenTelegramDoesntAskForIt() throws Exception {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), now.get());
        Side laptop = laptopAndDesk()[0];
        laptop.pass();
        assertEquals(State.SIGNED_IN, laptop.ended.get(0).state());
        assertEquals(0, passwordsSent(laptop), "no password asked: none sent " + laptop.bridge.requests);
        assertTrue(laptop.bridge.requests.stream().noneMatch(r -> r.contains("4821")), "nor ahead, anywhere: " + laptop.bridge.requests);
        Side other = laptopAndDesk()[0];
        other.bridge.after = FakeTelegramBridge.After.OTHER_INPUT;
        other.pass();
        assertTrue(other.bridge.requests.stream().noneMatch(r -> r.contains("4821")), "not on another step: " + other.bridge.requests);
        assertEquals(State.FAILED, other.ended.get(0).state());
        assertEquals(SignInTexts.telegramCantFinish(), other.ended.get(0).why(), "a step it can't do says why");
    }

    @Test
    void aKeptPasswordTelegramRefusesIsNeverSentAgainHereAndThePersonIsAsked() throws Exception {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "an old one", now.get());
        Side laptop = laptopWithPassword();
        laptop.pass();
        // Whose login it was isn't known at that step (the token could have let in another account): the vault's copy
        // stays for the other computers, and only the person's own typing replaces it.
        assertEquals("an old one", KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "not dropped on every computer");
        Side again = laptopWithPassword();
        again.pass();
        assertEquals(0, passwordsSent(again), "never sent by itself again here");
        SignInOutcome told = laptop.ended.get(0);
        assertEquals(State.NEEDS_PASSWORD, told.state());
        assertEquals(SignInTexts.telegramPasswordRefused(), told.why());
        BridgeSignIn.Step left = laptop.pending.get();
        assertNotNull(left);
        assertEquals(FakeTelegramBridge.PASSWORD_INCORRECT, left.stepId(), "the person types it at the step Telegram asks again");
    }

    /** Another computer that still had the refused password sends it again with a newer date: it's never sent by itself. */
    @Test
    void aRefusedPasswordBroughtBackIsNeverSentAgain() throws Exception {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "an old one", now.get());
        String old = String.valueOf(Settings.get().vaultSecrets().get(KEY));
        laptopWithPassword().pass();
        Settings.get().adoptVaultSecrets(Map.of(KEY, old.substring(0, old.indexOf(' ')) + " 2099-01-01T00:00:00Z"));
        assertEquals("an old one", KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "the newer value is kept");
        Side again = laptopWithPassword();
        again.pass();
        assertEquals(0, passwordsSent(again), "a password refused here is never sent by itself again");
        assertEquals(SignInTexts.needsTelegramPassword(), again.ended.get(0).why());
    }

    @Test
    void theBridgesOwnTroubleOnThePasswordForgetsNothing() throws Exception {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), now.get());
        Side laptop = laptopWithPassword();
        laptop.bridge.passwordAnswer = new FakeTelegramBridge.Answer(500, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"boom " + password() + "\"}");
        laptop.pass();
        assertEquals(password(), KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "a 5xx isn't the password's fault");
        assertEquals(SignInTexts.needsTelegramPassword(), laptop.ended.get(0).why());
        assertNotNull(laptop.pending.get(), "the login stays at its step");
    }

    @Test
    void thePasswordReachesNoLogNoLineAndNoNotice() throws Exception {
        PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Side laptop;
        try (PrintStream captured = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), now.get());
            laptop = laptopWithPassword();
            laptop.bridge.passwordAnswer = new FakeTelegramBridge.Answer(500, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"boom " + password() + "\"}");
            laptop.pass();
            laptop.bridge.passwordAnswer = null;
            laptop.bridge.password = "another";
            Side second = laptopWithPassword();
            second.bridge.password = "another";
            second.pass();
        } finally {
            System.setErr(was);
        }
        String said = err.toString(StandardCharsets.UTF_8) + laptop.lines + laptop.ended;
        assertFalse(said.contains("4821"), said);
        assertTrue(said.contains("two-step password"), "each step is logged: " + said);
    }
}

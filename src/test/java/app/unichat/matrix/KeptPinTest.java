package app.unichat.matrix;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.settings.KeptSecrets;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * X Chat's PIN, once the person typed it and X took it, is kept with the vault's secrets (sealed in the vault, on this
 * computer only in its machine-only settings), so every other computer of the person's signs in to X with it by itself
 * (2026-12-30: the person asked for it, typing it on each computer was a step by hand). A PIN X refused is never
 * submitted by itself again, on any computer: X's PIN tries are few.
 */
class KeptPinTest extends SharedSignInFixture {
    private static final String KEY = "pin.twitter.99";
    private static final String PIN_STEP = "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input";
    private static final String WRONG = "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Wrong PIN 1111, 9 tries left\"}";

    /** Whether no outcome of {@code s} says {@code pin}. */
    private static boolean neverShows(SharedSignIn s, String pin) {
        return s.outcomes().stream().map(SignInOutcome::why).allMatch(w -> w == null || !w.contains(pin));
    }

    private long pinsSent() {
        return requests.stream().filter(r -> r.contains("juicebox_pin/user_input")).count();
    }

    @Test
    void aPinXTookIsKeptWithTheVaultsSecrets() throws Exception {
        xAsksForThePin();
        answer("twitter", PIN_STEP, COMPLETE);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.SIGNED_IN, s.submitPin(Network.X, "99", "1234").get().state());
        assertEquals("1234", KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"));
        assertTrue(Settings.get().vaultSecrets().containsKey(KEY), Settings.get().vaultSecrets().keySet().toString());
        assertFalse(Settings.get().portable().containsKey(KEY), "never in the settings that travel in the clear part");
    }

    @Test
    void aWrongPinIsNeverKept() throws Exception {
        xAsksForThePin();
        answer("twitter", PIN_STEP, 403, WRONG);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.NEEDS_PIN, s.submitPin(Network.X, "99", "1111").get().state());
        assertNull(KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"));
    }

    @Test
    void aKeptPinSignsInWithoutThePerson() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1234 2026-11-30T10:00:00Z")); // from another computer, through the vault
        xAsksForThePin();
        answer("twitter", PIN_STEP, COMPLETE);
        assertEquals(List.of("X 99 SIGNED_IN"), states(signIn().signIn(List.of(session("twitter", "99", X_VALUES))).get()));
        assertTrue(requests.stream().anyMatch(r -> r.contains("juicebox_pin/user_input {\"pin\":\"1234\"}")), requests.toString());
    }

    @Test
    void aKeptPinXRefusesIsMarkedRefusedAndThePersonIsAsked() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111 2026-11-30T10:00:00Z"));
        xAsksForThePin();
        answer("twitter", PIN_STEP, 403, WRONG);
        SharedSignIn s = signIn();
        assertEquals(List.of("X 99 NEEDS_PIN"), states(s.signIn(List.of(session("twitter", "99", X_VALUES))).get()));
        assertNull(KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"));
        assertTrue(String.valueOf(Settings.get().vaultSecrets().get(KEY)).startsWith("refused "), "goes up marked, so every computer drops it");
        assertTrue(neverShows(s, "1111"), s.outcomes().toString());
    }

    /** Another computer that still had the old PIN sends it again: it's older than the refusal, and stays out. */
    @Test
    void aRefusedPinBroughtBackByAnotherComputerIsNeverTriedAgain() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111 2026-11-30T10:00:00Z"));
        xAsksForThePin();
        answer("twitter", PIN_STEP, 403, WRONG);
        signIn().signIn(List.of(session("twitter", "99", X_VALUES))).get();
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111 2026-11-30T10:00:00Z"));
        assertNull(KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"), "the refusal is newer");
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111 2099-01-01T00:00:00Z"));
        long before = pinsSent();
        assertEquals(List.of("X 99 NEEDS_PIN"), states(signIn().signIn(List.of(session("twitter", "99", X_VALUES))).get()),
                "after a restart too");
        assertEquals(before, pinsSent(), "a PIN refused here is never sent by itself again: " + requests);
    }

    @Test
    void aNewPinTypedWinsOverAnOlderOneFromTheVault() throws Exception {
        xAsksForThePin();
        answer("twitter", PIN_STEP, COMPLETE);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        s.submitPin(Network.X, "99", "2222").get();
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111 2020-01-01T00:00:00Z"));
        assertEquals("2222", KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"));
    }

    @Test
    void theBridgesOwnTroubleKeepsTheKeptPin() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1234 2026-11-30T10:00:00Z"));
        xAsksForThePin();
        answer("twitter", PIN_STEP, 500, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"boom 1234\"}");
        SharedSignIn s = signIn();
        List<String> out = states(s.signIn(List.of(session("twitter", "99", X_VALUES))).get());
        assertEquals("1234", KeptSecrets.get(KeptSecrets.Kind.PIN, "twitter", "99"), "a 5xx isn't the PIN's fault: " + out);
        assertTrue(neverShows(s, "1234"), s.outcomes().toString());
    }

    /** A failure on the way (the bridge's own words) never shows the kept PIN, as it never shows a typed one. */
    @Test
    void aFailureNeverShowsTheKeptPin() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1234 2026-11-30T10:00:00Z"));
        answer("twitter", "/v3/whoami", 500, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"boom 1234\"}");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertTrue(s.outcomes().stream().anyMatch(o -> o.state() == State.FAILED), s.outcomes().toString());
        assertTrue(neverShows(s, "1234"), s.outcomes().toString());
    }

    @Test
    void onlyAKeptPinsShapeIsTakenFromTheVault() {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "12a4 2026-11-30T10:00:00Z", "pin.twitter.../x", "1234 2026-11-30T10:00:00Z"));
        Settings.get().adoptVaultSecrets(Map.of("pin.twitter.98", "1234 yesterday", "pin.twitter.97", "1234"));
        assertTrue(Settings.get().vaultSecrets().keySet().stream().noneMatch(k -> k.startsWith("pin.")), Settings.get().vaultSecrets().toString());
    }
}

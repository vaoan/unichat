package app.unichat.matrix;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome.State;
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
 * (2026-12-30: the person asked for it, typing it on each computer was a step by hand).
 */
class KeptPinTest extends SharedSignInFixture {
    private static final String KEY = "pin.twitter.99";

    @Test
    void aPinXTookIsKeptWithTheVaultsSecrets() throws Exception {
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", COMPLETE);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.SIGNED_IN, s.submitPin(Network.X, "99", "1234").get().state());
        assertEquals(Map.of(KEY, "1234"), Settings.get().vaultSecrets().entrySet().stream()
                .filter(e -> e.getKey().startsWith("pin.")).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        assertFalse(Settings.get().portable().containsKey(KEY), "never in the settings that travel in the clear part");
    }

    @Test
    void aWrongPinIsNeverKept() throws Exception {
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input",
                403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Wrong PIN, 9 tries left\"}");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.NEEDS_PIN, s.submitPin(Network.X, "99", "1111").get().state());
        assertNull(Settings.get().getString(KEY));
    }

    @Test
    void aKeptPinSignsInWithoutThePerson() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1234")); // from another computer, through the vault
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", COMPLETE);
        List<String> out = states(signIn().signIn(List.of(session("twitter", "99", X_VALUES))).get());
        assertEquals(List.of("X 99 SIGNED_IN"), out);
        assertTrue(requests.stream().anyMatch(r -> r.contains("juicebox_pin/user_input {\"pin\":\"1234\"}")), requests.toString());
    }

    @Test
    void aKeptPinXRefusesIsForgottenAndThePersonIsAsked() throws Exception {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "1111"));
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input",
                403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Wrong PIN 1111, 9 tries left\"}");
        SharedSignIn s = signIn();
        List<String> out = states(s.signIn(List.of(session("twitter", "99", X_VALUES))).get());
        assertEquals(List.of("X 99 NEEDS_PIN"), out, "the login waits for the person's");
        assertNull(Settings.get().getString(KEY), "never tried again");
        assertTrue(s.outcomes().stream().allMatch(o -> o.why() == null || !o.why().contains("1111")), s.outcomes().toString());
    }

    @Test
    void onlyAPinShapedValueIsTakenFromTheVault() {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "12a4", "pin.twitter.../x", "1234"));
        assertNull(Settings.get().getString(KEY));
        assertTrue(Settings.get().vaultSecrets().keySet().stream().noneMatch(k -> k.startsWith("pin.")), Settings.get().vaultSecrets().toString());
    }
}

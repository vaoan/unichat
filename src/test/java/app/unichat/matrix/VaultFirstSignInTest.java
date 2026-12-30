package app.unichat.matrix;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The vault's values are the ones every computer uses: an account signed in here with other values than the vault's
 * takes the vault's, through its bridge's own login (which keeps the login and replaces its cookies). A computer kept
 * the old session it had while the vault had the one another computer signed in with (2026-12-29: Instagram and
 * Messenger on Windows).
 */
class VaultFirstSignInTest extends SharedSignInFixture {
    private static final String CONNECTED = "{\"logins\":[{\"id\":\"4242\",\"state\":{\"state_event\":\"CONNECTED\"}}]}";

    private static String hashOf(Map<String, String> fields) {
        return session("instagram", "4242", fields).valuesHash();
    }

    private static Map<String, String> older() {
        Map<String, String> m = new HashMap<>(IG);
        m.put("sessionid", "ig-sess-older");
        return m;
    }

    private long submits() {
        return requestsTo("instagram").stream().filter(r -> r.contains("/v3/login/step/")).count();
    }

    @Test
    void aSignedInAccountWithOtherValuesThanTheVaultsTakesTheVaults() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(Map.of("instagram/4242", hashOf(older())));
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), s.signIn(List.of(session("instagram", "4242", IG))).get().stream()
                .map(o -> o.network() + " " + o.account() + " " + o.state()).toList());
        assertEquals(1, submits(), requests.toString());
    }

    @Test
    void aSignedInAccountWithTheVaultsValuesIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(Map.of("instagram/4242", hashOf(IG)));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(0, submits(), requests.toString());
    }

    /** Values this computer can't read of its own (a bridge that keeps none to read): left alone, as before. */
    @Test
    void aSignedInAccountWhoseValuesArentKnownHereIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(Map.of());
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(0, submits(), requests.toString());
    }

    /** Taken once: the next round (this computer's values not read again yet) asks the bridge nothing more. */
    @Test
    void theVaultsValuesAreTakenOnce() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(Map.of("instagram/4242", hashOf(older())));
        var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(1, submits(), requests.toString());
    }

    /**
     * The vault's refused in place of values that work here: nothing shown (it works meanwhile, nothing to sign in again),
     * and not tried again until the vault's change.
     */
    @Test
    void theVaultsRefusedInPlaceOfWorkingValuesIsQuiet() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"expired\"}");
        SharedSignIn s = signIn();
        s.here(Map.of("instagram/4242", hashOf(older())));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(List.of(), s.outcomes(), "nothing shown");
        var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(1, submits(), requests.toString());
    }

    /**
     * The bridge's own trouble while replacing working values: nothing shown, and its retry waits, even once the bridge's
     * logins are read again and list it working (it was never shown failed: no flip between failed and signed in).
     */
    @Test
    void aFailureReplacingWorkingValuesIsQuietAndItsRetryWaits() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 500, "{\"errcode\":\"M_UNKNOWN\",\"error\":\"busy\"}");
        SharedSignIn s = signIn();
        s.here(Map.of("instagram/4242", hashOf(older())));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(List.of(), s.outcomes(), "nothing shown");
        s.signedInHere(app.unichat.model.Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "CONNECTED")));
        assertEquals(List.of(), s.outcomes(), "not said signed in from the vault: it wasn't");
        var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(1, submits(), "its retry waits: " + requests);
    }
}

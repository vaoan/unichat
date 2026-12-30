package app.unichat.matrix;

import app.unichat.support.SharedSession;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The vault's values are the ones every computer uses: an account signed in here with other values than the vault's
 * takes the vault's, through its bridge's own login (which keeps the login and replaces its cookies). A computer kept
 * the old session it had while the vault had the one another computer signed in with (2026-12-29: Instagram and
 * Messenger on Windows).
 */
class VaultFirstSignInTest extends SharedSignInFixture {
    private static final String CONNECTED = "{\"logins\":[{\"id\":\"4242\",\"state\":{\"state_event\":\"CONNECTED\"}}]}";

    private static List<SharedSession> mine(Map<String, String> fields) {
        return List.of(session("instagram", "4242", fields));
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
        s.here(mine(older()));
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), s.signIn(List.of(session("instagram", "4242", IG))).get().stream()
                .map(o -> o.network() + " " + o.account() + " " + o.state()).toList());
        assertEquals(1, submits(), requests.toString());
    }

    @Test
    void aSignedInAccountWithTheVaultsValuesIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(mine(IG));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(0, submits(), requests.toString());
    }

    /** Values this computer can't read of its own (a bridge that keeps none to read): left alone, as before. */
    @Test
    void aSignedInAccountWhoseValuesArentKnownHereIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(List.of());
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(0, submits(), requests.toString());
    }

    /** Taken once: the next round (this computer's values not read again yet) asks the bridge nothing more. */
    @Test
    void theVaultsValuesAreTakenOnce() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(mine(older()));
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
        s.here(mine(older()));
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
        s.here(mine(older()));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(List.of(), s.outcomes(), "nothing shown");
        s.signedInHere(app.unichat.model.Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "CONNECTED")));
        assertEquals(List.of(), s.outcomes(), "not said signed in from the vault: it wasn't");
        var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(1, submits(), "its retry waits: " + requests);
    }

    /** Another CSRF token than the vault's, the same session: left alone, a site renewing its token is no other session. */
    @Test
    void theSameSessionWithARenewedTokenIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        Map<String, String> renewed = new HashMap<>(IG);
        renewed.put("csrftoken", "ig-csrf-renewed");
        s.here(mine(renewed));
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(0, submits(), requests.toString());
    }

    /**
     * Two computers whose sites renew the session itself after each sign-in: each takes the other's at most once a day,
     * so their sign-ins stay bounded instead of one each round.
     */
    @Test
    void sessionsRenewedOnTwoComputersAreReplacedOnceADayAtMost() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        for (int round = 0; round < 5; round++) {
            Map<String, String> here = new HashMap<>(IG);
            here.put("sessionid", "ig-sess-here-" + round);
            Map<String, String> vaults = new HashMap<>(IG);
            vaults.put("sessionid", "ig-sess-other-" + round);
            s.here(mine(here));
            var _ = s.signIn(List.of(session("instagram", "4242", vaults))).get();
        }
        assertEquals(1, submits(), "once in the day: " + requests);
        now.set(now.get().plus(SharedSignIn.REPLACE_EVERY));
        s.here(mine(older()));
        var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(2, submits(), "again the next day");
    }

    /** The day's limit outlives a restart: a launch after a replacement doesn't replace again before the day is over. */
    @Test
    void theDailyLimitOutlivesARestart() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn first = signIn();
        first.here(mine(older()));
        var _ = first.signIn(List.of(session("instagram", "4242", IG))).get();
        SharedSignIn relaunched = signIn();
        Map<String, String> renewed = new HashMap<>(IG);
        renewed.put("sessionid", "ig-sess-renewed");
        relaunched.here(mine(older()));
        var _ = relaunched.signIn(List.of(session("instagram", "4242", renewed))).get();
        assertEquals(1, submits(), "not again the same day: " + requests);
    }

    /** A sign-in with the vault's session says so in the log, by the network's name alone: what it did is checkable. */
    @Test
    void aSignInWithTheVaultsSessionIsLogged() throws Exception {
        answer("instagram", "/v3/whoami", CONNECTED);
        SharedSignIn s = signIn();
        s.here(mine(older()));
        java.io.PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream captured = new java.io.PrintStream(err, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(captured);
            var _ = s.signIn(List.of(session("instagram", "4242", IG))).get();
        } finally {
            System.setErr(was);
        }
        String logged = err.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(logged.contains("Shared sign-in: instagram signed in with the vault's session"), logged);
        assertFalse(logged.contains("ig-sess"), logged);
    }
}

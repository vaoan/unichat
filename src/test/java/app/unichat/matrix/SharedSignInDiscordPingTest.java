package app.unichat.matrix;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.support.I18n;
import app.unichat.support.SharedSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Legacy Discord's sign-in from the vault, by what its bot's {@code ping} answers first (mautrix-discord commands.go
 * {@code fnPing}, with Unichat's ping-before-connect.patch). Every value here is made up.
 */
class SharedSignInDiscordPingTest {
    private static final Instant AT = Instant.parse("2026-12-24T10:00:00Z");
    private static final String TOKEN = "MTExMTExMTExMTExMTExMTEx" + ".GaBcDe." + "abcdefghijklmnopqrstuvwxyz0123";
    private static final String REFUSED = "cloud.sessions.refused.discordPingTest";
    private final List<String> botCommands = new CopyOnWriteArrayList<>();

    @AfterEach
    void forget() {
        app.unichat.settings.Settings.get().set(REFUSED, null);
        app.unichat.settings.Settings.get().set(REFUSED + ".replaced", null);
    }

    private SharedSignIn signIn(SharedSignIn.BotQuery bot) {
        return new SharedSignIn(n -> null, n -> { }, (n, c) -> {
            botCommands.add(c);
            return bot.query(n, c);
        }, Duration.ofDays(365), new RefusedValues(REFUSED), new SettingMap(REFUSED + ".replaced"), () -> AT);
    }

    private static List<SharedSession> discord() {
        return List.of(new SharedSession("discord", "1234567890", AT, false, Map.of("token", TOKEN)));
    }

    /** The patched bridge, holding a token whose connect Discord refused (HTTP 403): it's signed in here, not again. */
    @Test
    void aTokenStoredButNotConnectedIsLeftAlone() throws Exception {
        SharedSignIn s = signIn((n, c) -> "You have a Discord token stored, but are not connected for some reason 🤔");
        assertEquals(List.of(), s.signIn(discord()).get());
        assertEquals(List.of("ping"), botCommands, "no login-token on top of the stored one");
    }

    /** v0.7.7's ping panicked on a session that never connected: no answer, and the log said only "MatrixException". */
    @Test
    void aPingWithNoAnswerFailsAndTheLogSaysWhy() throws Exception {
        String noReply = I18n.t("bot.noReply", Network.DISCORD.displayName());
        PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<SignInOutcome> out;
        try (PrintStream captured = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            out = signIn((n, c) -> { throw new MatrixException(0, null, noReply); }).signIn(discord()).get();
        } finally {
            System.setErr(was);
        }
        assertEquals(1, out.size());
        assertEquals(State.FAILED, out.get(0).state());
        assertEquals(List.of("ping"), botCommands);
        String logged = err.toString(StandardCharsets.UTF_8);
        assertTrue(logged.contains("Shared sign-in: discord couldn't go on (MatrixException: " + noReply + ")"), logged);
        assertFalse(logged.contains(TOKEN), logged);
    }

    /** A bot's answer that repeats the token never reaches the log with it. */
    @Test
    void theLoggedReasonNeverCarriesTheToken() throws Exception {
        PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        try (PrintStream captured = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            signIn((n, c) -> { throw new MatrixException(0, null, "bad " + TOKEN); }).signIn(discord()).get();
        } finally {
            System.setErr(was);
        }
        String logged = err.toString(StandardCharsets.UTF_8);
        assertTrue(logged.contains("couldn't go on (MatrixException: bad …)"), logged);
        assertFalse(logged.contains(TOKEN), logged);
    }

    /**
     * A stored token other than the vault's, Discord refusing it ("not connected"): the vault's goes in its place, so every
     * computer holds the same one. The same token stays (above): sending it again changes nothing.
     */
    @Test
    void aStoredTokenOtherThanTheVaultsTakesTheVaults() throws Exception {
        SharedSignIn s = signIn((n, c) -> c.equals("ping") ? "You have a Discord token stored, but are not connected for some reason 🤔"
                : "Successfully logged in as @someone");
        s.here(List.of(new SharedSession("discord", "1234567890", AT, false, Map.of("token", "otro-token"))));
        assertEquals(List.of(State.SIGNED_IN), s.signIn(discord()).get().stream().map(SignInOutcome::state).toList());
        assertEquals(List.of("ping", "login-token user " + TOKEN), botCommands);
    }
}

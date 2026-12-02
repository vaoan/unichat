package app.unichat.server;

import app.unichat.Present;
import app.unichat.bridge.BridgeStates;
import app.unichat.support.SharedSession;
import com.fasterxml.jackson.core.JsonProcessingException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each cookie/token bridge's working logins, read from its own SQLite database for the vault. Every database here is
 * made by the test with the bridges' own schemas (mautrix-go's {@code 00-latest.sql}, legacy Discord's {@code "user"});
 * every value is made up.
 */
class BridgeSessionsTest {
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final String TWITTER = BridgeDatabases.TWITTER;
    private static final String INSTAGRAM = BridgeDatabases.INSTAGRAM;
    private static final String DISCORD_TOKEN = BridgeDatabases.DISCORD_TOKEN;

    @TempDir Path dir;
    private final BridgeStates states = new BridgeStates();
    @SuppressWarnings("NullAway.Init") // set before each test, from JUnit's temp folder
    private BridgeDatabases dbs;

    @BeforeEach
    void databases() {
        dbs = new BridgeDatabases(dir);
    }

    private void state(String bridge, String remoteId, String event) throws JsonProcessingException {
        BridgeDatabases.state(states, bridge, remoteId, event);
    }

    @Test
    void aWorkingLoginsValuesAreRead() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        Map<String, List<SharedSession>> read = new BridgeSessions(dir, states).read(NOW);
        assertEquals(List.of(new SharedSession("twitter", "1234", NOW, false, Map.of("ct0", "csrf1", "auth_token", "auth1"))),
                read.get("twitter"));
    }

    @Test
    void aLoginNotReportedWorkingIsPresentWithoutValues() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        dbs.login("twitter", "5678", TWITTER);
        state("twitter", "1234", "BAD_CREDENTIALS");
        assertEquals(List.of(new SharedSession("twitter", "1234", NOW, false, Map.of()),
                        new SharedSession("twitter", "5678", NOW, false, Map.of())),
                new BridgeSessions(dir, states).read(NOW).get("twitter"), "the second never reported at all");
    }

    @Test
    void metasErasedCookiesArePresentWithoutValues() throws Exception {
        dbs.bridgev2("instagram");
        dbs.login("instagram", "42", "{\"cookies\":{}}");
        dbs.login("instagram", "43", INSTAGRAM);
        state("instagram", "42", "CONNECTED");
        state("instagram", "43", "CONNECTED");
        assertEquals(List.of(new SharedSession("instagram", "42", NOW, false, Map.of()),
                        new SharedSession("instagram", "43", NOW, false,
                                Map.of("sessionid", "s1", "csrftoken", "c1", "ds_user_id", "42", "mid", "m1", "ig_did", "d1"))),
                new BridgeSessions(dir, states).read(NOW).get("instagram"));
    }

    @Test
    void legacyDiscordsTokenIsRead() throws Exception {
        dbs.legacyDiscord("100000000000000000", DISCORD_TOKEN);
        state("discord", "100000000000000000", "CONNECTED");
        assertEquals(List.of(new SharedSession("discord", "100000000000000000", NOW, false, Map.of("token", DISCORD_TOKEN))),
                new BridgeSessions(dir, states).read(NOW).get("discord"));
    }

    @Test
    void aDiscordBotTokenIsPresentWithoutValues() throws Exception {
        dbs.legacyDiscord("100000000000000000", "Bot " + DISCORD_TOKEN);
        state("discord", "100000000000000000", "CONNECTED");
        assertEquals(List.of(new SharedSession("discord", "100000000000000000", NOW, false, Map.of())),
                new BridgeSessions(dir, states).read(NOW).get("discord"));
    }

    @Test
    void aBridgeWithNoLoginIsReadAsEmpty() throws Exception {
        dbs.bridgev2("slack");
        assertEquals(List.of(), new BridgeSessions(dir, states).read(NOW).get("slack"));
    }

    @Test
    void aDatabaseThatCantBeReadSaysNothing() throws Exception {
        BridgeSessions sessions = new BridgeSessions(dir, states);
        assertFalse(sessions.read(NOW).containsKey("slack"), "missing");

        Files.createDirectories(dir.resolve("slack"));
        Files.writeString(dbs.db("slack"), "this is not a database, it only sits where one would");
        assertFalse(sessions.read(NOW).containsKey("slack"), "not SQLite");

        Files.delete(dbs.db("slack"));
        dbs.sql("slack", "CREATE TABLE \"user\" (bridge_id TEXT, mxid TEXT)");
        assertFalse(sessions.read(NOW).containsKey("slack"), "no user_login (mid-upgrade)");

        dbs.sql("discord", "CREATE TABLE \"user\" (mxid TEXT)");
        assertFalse(sessions.read(NOW).containsKey("discord"), "no discord_token column");
    }

    @Test
    void googleMessagesIsNeverRead() throws Exception {
        dbs.bridgev2("gmessages");
        dbs.login("gmessages", "1", "{\"session\":{\"made\":\"up\"}}");
        state("gmessages", "1", "CONNECTED");
        AtomicInteger opened = new AtomicInteger();
        Map<String, List<SharedSession>> read = new BridgeSessions(dir, states, line -> { }, db -> {
            opened.incrementAndGet();
            return BridgeSessions.openReadOnly(db);
        }).read(NOW);
        assertFalse(read.containsKey("gmessages"));
        assertEquals(0, opened.get());
    }

    @Test
    void anUnchangedDatabaseIsNotReadAgain() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        AtomicInteger opened = new AtomicInteger();
        BridgeSessions sessions = new BridgeSessions(dir, states, line -> { }, db -> {
            opened.incrementAndGet();
            return BridgeSessions.openReadOnly(db);
        });
        Map<String, List<SharedSession>> first = sessions.read(NOW);
        assertEquals(1, opened.get());
        assertEquals(first, sessions.read(NOW));
        assertEquals(1, opened.get(), "same size and time: not opened again");

        state("twitter", "1234", "BAD_CREDENTIALS");
        assertEquals(Map.of(), Present.of(sessions.read(NOW).get("twitter")).getFirst().fields(), "the state is looked at every time");
        assertEquals(1, opened.get());

        dbs.login("twitter", "5678", TWITTER);
        Files.setLastModifiedTime(dbs.db("twitter"), FileTime.from(NOW));
        assertEquals(2, Present.of(sessions.read(NOW).get("twitter")).size());
        assertEquals(2, opened.get(), "changed: read again");

        Files.writeString(dir.resolve("twitter").resolve("twitter.db-wal"), "made-up wal");
        sessions.read(NOW);
        assertEquals(3, opened.get(), "a write-ahead log that appeared is a change too");
    }

    @Test
    void aDatabaseThatFailedIsTriedAgain() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        AtomicInteger opened = new AtomicInteger();
        BridgeSessions sessions = new BridgeSessions(dir, states, line -> { }, db -> {
            if (opened.incrementAndGet() == 1) throw new SQLException("database is locked");
            return BridgeSessions.openReadOnly(db);
        });
        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertTrue(sessions.read(NOW).containsKey("twitter"), "locked a moment: read once it isn't");
    }

    @Test
    void itOpensTheDatabaseReadOnly() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        Files.setLastModifiedTime(dbs.db("twitter"), FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        byte[] before = Files.readAllBytes(dbs.db("twitter"));
        FileTime time = Files.getLastModifiedTime(dbs.db("twitter"));

        new BridgeSessions(dir, states).read(NOW);

        assertArrayEquals(before, Files.readAllBytes(dbs.db("twitter")));
        assertEquals(time, Files.getLastModifiedTime(dbs.db("twitter")));
        try (Connection c = BridgeSessions.openReadOnly(dbs.db("twitter")); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate("DELETE FROM user_login"));
        }
    }

    @Test
    void aFailureIsSaidOnceUntilItChanges() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        List<String> said = new ArrayList<>();
        List<SQLException> failures = new ArrayList<>(List.of(
                new SQLException("made-up secret in a message"), new SQLException("made-up secret in a message"),
                new SQLTimeoutException("made-up secret in a message")));
        AtomicInteger opened = new AtomicInteger();
        BridgeSessions sessions = new BridgeSessions(dir, states, said::add, db -> {
            opened.incrementAndGet();
            if (!failures.isEmpty()) throw failures.removeFirst();
            return BridgeSessions.openReadOnly(db);
        });

        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertEquals(2, opened.get(), "a failure keeps nothing: each read tries again");
        assertEquals(1, said.size(), "the same failure is said once: " + said);
        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertEquals(2, said.size(), "another failure is said: " + said);
        assertTrue(said.get(1).contains("twitter") && said.get(1).contains("SQLTimeoutException"), said.get(1));

        assertTrue(sessions.read(NOW).containsKey("twitter"));
        failures.add(new SQLException("made-up secret in a message"));
        dbs.login("twitter", "5678", TWITTER);
        Files.setLastModifiedTime(dbs.db("twitter"), FileTime.from(NOW));
        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertEquals(3, said.size(), "after a read that worked, a failure is said again: " + said);
        for (String line : said) assertFalse(line.contains("secret"), "never the exception's message: " + line);
    }

    @Test
    @SuppressFBWarnings(value = {"SQL_INJECTION_JDBC", "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE"}, justification = "writes a fixture database with the test's own SQL")
    void aDatabaseTheBridgeIsWritingIsRead() throws Exception {
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        try (Connection bridge = dbs.writer("twitter"); Statement s = bridge.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute(BridgeDatabases.insertLogin("twitter", "5678", TWITTER));
            s.execute("BEGIN IMMEDIATE");
            s.execute(BridgeDatabases.insertLogin("twitter", "9999", TWITTER));
            assertTrue(Files.exists(dbs.db("twitter").resolveSibling("twitter.db-wal")), "the bridge's write-ahead log");

            List<SharedSession> read = Present.of(new BridgeSessions(dir, states).read(NOW).get("twitter"));

            assertEquals(List.of("1234", "5678"), read.stream().map(SharedSession::account).toList(),
                    "what the bridge committed, not what it's still writing");
            assertEquals(Map.of("ct0", "csrf1", "auth_token", "auth1"), read.getFirst().fields());
            s.execute("COMMIT");
        }
    }
}

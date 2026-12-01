package app.unichat.server;

import app.unichat.Present;
import app.unichat.bridge.BridgeStates;
import app.unichat.support.SharedSession;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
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
    private static final String TWITTER = "{\"cookies\":\"ct0=csrf1; auth_token=auth1\"}";
    private static final String INSTAGRAM = "{\"cookies\":{\"sessionid\":\"s1\",\"csrftoken\":\"c1\",\"ds_user_id\":\"42\","
            + "\"mid\":\"m1\",\"ig_did\":\"d1\"}}";
    private static final String DISCORD_TOKEN = "MTAwMDAwMDAwMDAwMDAwMDAw.Gabcde.abcdefghijklmnopqrstuvwxyz0123";

    @TempDir Path dir;
    private final BridgeStates states = new BridgeStates();

    private Path db(String bridge) {
        return BridgeConfig.database(dir.resolve(bridge), bridge);
    }

    @SuppressFBWarnings(value = {"SQL_INJECTION_JDBC", "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE"}, justification = "builds a fixture database with the test's own SQL")
    private void sql(String bridge, String... sql) throws IOException, SQLException {
        Files.createDirectories(dir.resolve(bridge));
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db(bridge)); Statement s = c.createStatement()) {
            for (String q : sql) s.execute(q);
        }
    }

    /** mautrix-go bridgev2's tables, as its 00-latest.sql makes them. */
    private void bridgev2(String bridge) throws IOException, SQLException {
        sql(bridge, """
                CREATE TABLE "user" (bridge_id TEXT NOT NULL, mxid TEXT NOT NULL, management_room TEXT, access_token TEXT,
                    PRIMARY KEY (bridge_id, mxid))""", """
                CREATE TABLE user_login (bridge_id TEXT NOT NULL, user_mxid TEXT NOT NULL, id TEXT NOT NULL,
                    remote_name TEXT NOT NULL, remote_profile jsonb, space_room TEXT, metadata jsonb NOT NULL,
                    PRIMARY KEY (bridge_id, id),
                    CONSTRAINT user_login_user_fkey FOREIGN KEY (bridge_id, user_mxid) REFERENCES "user" (bridge_id, mxid)
                    ON DELETE CASCADE ON UPDATE CASCADE)""",
                "INSERT INTO \"user\" (bridge_id, mxid) VALUES ('" + bridge + "', '@yo:localhost')");
    }

    private void login(String bridge, String id, String metadata) throws IOException, SQLException {
        sql(bridge, "INSERT INTO user_login (bridge_id, user_mxid, id, remote_name, metadata) VALUES ('" + bridge
                + "', '@yo:localhost', '" + id + "', 'Someone', '" + metadata + "')");
    }

    /** Legacy mautrix-discord v0.7.7's "user" table (database/upgrades/00-latest-revision.sql). */
    private void legacyDiscord(String dcid, String token) throws IOException, SQLException {
        sql("discord", """
                CREATE TABLE "user" (mxid TEXT PRIMARY KEY, dcid TEXT UNIQUE, discord_token TEXT, management_room TEXT,
                    space_room TEXT, dm_space_room TEXT, read_state_version INTEGER NOT NULL DEFAULT 0, heartbeat_session jsonb)""",
                "INSERT INTO \"user\" (mxid, dcid, discord_token) VALUES ('@yo:localhost', '" + dcid + "', '" + token + "')",
                "INSERT INTO \"user\" (mxid) VALUES ('@other:localhost')");
    }

    private void state(String bridge, String remoteId, String event) throws JsonProcessingException {
        states.record(bridge, new ObjectMapper().readTree("{\"state_event\":\"" + event + "\",\"remote_id\":\"" + remoteId + "\"}"), 1);
    }

    @Test
    void aWorkingLoginsValuesAreRead() throws Exception {
        bridgev2("twitter");
        login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        Map<String, List<SharedSession>> read = new BridgeSessions(dir, states).read(NOW);
        assertEquals(List.of(new SharedSession("twitter", "1234", NOW, false, Map.of("ct0", "csrf1", "auth_token", "auth1"))),
                read.get("twitter"));
    }

    @Test
    void aLoginNotReportedWorkingIsPresentWithoutValues() throws Exception {
        bridgev2("twitter");
        login("twitter", "1234", TWITTER);
        login("twitter", "5678", TWITTER);
        state("twitter", "1234", "BAD_CREDENTIALS");
        assertEquals(List.of(new SharedSession("twitter", "1234", NOW, false, Map.of()),
                        new SharedSession("twitter", "5678", NOW, false, Map.of())),
                new BridgeSessions(dir, states).read(NOW).get("twitter"), "the second never reported at all");
    }

    @Test
    void metasErasedCookiesArePresentWithoutValues() throws Exception {
        bridgev2("instagram");
        login("instagram", "42", "{\"cookies\":{}}");
        login("instagram", "43", INSTAGRAM);
        state("instagram", "42", "CONNECTED");
        state("instagram", "43", "CONNECTED");
        assertEquals(List.of(new SharedSession("instagram", "42", NOW, false, Map.of()),
                        new SharedSession("instagram", "43", NOW, false,
                                Map.of("sessionid", "s1", "csrftoken", "c1", "ds_user_id", "42", "mid", "m1", "ig_did", "d1"))),
                new BridgeSessions(dir, states).read(NOW).get("instagram"));
    }

    @Test
    void legacyDiscordsTokenIsRead() throws Exception {
        legacyDiscord("100000000000000000", DISCORD_TOKEN);
        state("discord", "100000000000000000", "CONNECTED");
        assertEquals(List.of(new SharedSession("discord", "100000000000000000", NOW, false, Map.of("token", DISCORD_TOKEN))),
                new BridgeSessions(dir, states).read(NOW).get("discord"));
    }

    @Test
    void aDiscordBotTokenIsPresentWithoutValues() throws Exception {
        legacyDiscord("100000000000000000", "Bot " + DISCORD_TOKEN);
        state("discord", "100000000000000000", "CONNECTED");
        assertEquals(List.of(new SharedSession("discord", "100000000000000000", NOW, false, Map.of())),
                new BridgeSessions(dir, states).read(NOW).get("discord"));
    }

    @Test
    void aBridgeWithNoLoginIsReadAsEmpty() throws Exception {
        bridgev2("slack");
        assertEquals(List.of(), new BridgeSessions(dir, states).read(NOW).get("slack"));
    }

    @Test
    void aDatabaseThatCantBeReadSaysNothing() throws Exception {
        BridgeSessions sessions = new BridgeSessions(dir, states);
        assertFalse(sessions.read(NOW).containsKey("slack"), "missing");

        Files.createDirectories(dir.resolve("slack"));
        Files.writeString(db("slack"), "this is not a database, it only sits where one would");
        assertFalse(sessions.read(NOW).containsKey("slack"), "not SQLite");

        Files.delete(db("slack"));
        sql("slack", "CREATE TABLE \"user\" (bridge_id TEXT, mxid TEXT)");
        assertFalse(sessions.read(NOW).containsKey("slack"), "no user_login (mid-upgrade)");

        sql("discord", "CREATE TABLE \"user\" (mxid TEXT)");
        assertFalse(sessions.read(NOW).containsKey("discord"), "no discord_token column");
    }

    @Test
    void googleMessagesIsNeverRead() throws Exception {
        bridgev2("gmessages");
        login("gmessages", "1", "{\"session\":{\"made\":\"up\"}}");
        state("gmessages", "1", "CONNECTED");
        AtomicInteger opened = new AtomicInteger();
        Map<String, List<SharedSession>> read = new BridgeSessions(dir, states, db -> {
            opened.incrementAndGet();
            return BridgeSessions.openReadOnly(db);
        }).read(NOW);
        assertFalse(read.containsKey("gmessages"));
        assertEquals(0, opened.get());
    }

    @Test
    void anUnchangedDatabaseIsNotReadAgain() throws Exception {
        bridgev2("twitter");
        login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        AtomicInteger opened = new AtomicInteger();
        BridgeSessions sessions = new BridgeSessions(dir, states, db -> {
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

        login("twitter", "5678", TWITTER);
        Files.setLastModifiedTime(db("twitter"), FileTime.from(NOW));
        assertEquals(2, Present.of(sessions.read(NOW).get("twitter")).size());
        assertEquals(2, opened.get(), "changed: read again");

        Files.writeString(dir.resolve("twitter").resolve("twitter.db-wal"), "made-up wal");
        sessions.read(NOW);
        assertEquals(3, opened.get(), "a write-ahead log that appeared is a change too");
    }

    @Test
    void aDatabaseThatFailedIsTriedAgain() throws Exception {
        bridgev2("twitter");
        login("twitter", "1234", TWITTER);
        AtomicInteger opened = new AtomicInteger();
        BridgeSessions sessions = new BridgeSessions(dir, states, db -> {
            if (opened.incrementAndGet() == 1) throw new SQLException("database is locked");
            return BridgeSessions.openReadOnly(db);
        });
        assertFalse(sessions.read(NOW).containsKey("twitter"));
        assertTrue(sessions.read(NOW).containsKey("twitter"), "locked a moment: read once it isn't");
    }

    @Test
    void itOpensTheDatabaseReadOnly() throws Exception {
        bridgev2("twitter");
        login("twitter", "1234", TWITTER);
        state("twitter", "1234", "CONNECTED");
        Files.setLastModifiedTime(db("twitter"), FileTime.from(Instant.parse("2026-01-01T00:00:00Z")));
        byte[] before = Files.readAllBytes(db("twitter"));
        FileTime time = Files.getLastModifiedTime(db("twitter"));

        new BridgeSessions(dir, states).read(NOW);

        assertArrayEquals(before, Files.readAllBytes(db("twitter")));
        assertEquals(time, Files.getLastModifiedTime(db("twitter")));
        try (Connection c = BridgeSessions.openReadOnly(db("twitter")); Statement s = c.createStatement()) {
            assertThrows(SQLException.class, () -> s.executeUpdate("DELETE FROM user_login"));
        }
    }
}

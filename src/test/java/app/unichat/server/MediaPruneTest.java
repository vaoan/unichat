package app.unichat.server;

import java.sql.SQLException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaPruneTest {
    @TempDir Path dir;
    private final Instant now = Instant.parse("2026-11-20T12:00:00Z");

    @SuppressFBWarnings(value = {"SQL_INJECTION_JDBC", "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE"}, justification = "builds or reads a fixture database with the test's own SQL")
    private Path bridgeDb() throws SQLException {
        Path db = dir.resolve("discord.db");
        long old = now.minus(Duration.ofDays(30)).toEpochMilli();
        long recent = now.minus(Duration.ofDays(1)).toEpochMilli();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE discord_file (url TEXT, encrypted BOOLEAN, mxc TEXT NOT NULL, id TEXT, emoji_name TEXT,"
                    + " size BIGINT NOT NULL, mime_type TEXT NOT NULL, timestamp BIGINT NOT NULL)");
            s.execute("CREATE TABLE puppet (id TEXT, avatar_url TEXT)");
            s.execute("CREATE TABLE guild (dcid TEXT, avatar_url TEXT)");
            s.execute("CREATE TABLE portal (dcid TEXT, avatar_url TEXT)");
            s.execute("INSERT INTO discord_file VALUES"
                    + " ('u1', 0, 'mxc://localhost/oldBig', NULL, NULL, 5000000, 'image/png', " + old + "),"
                    + " ('u2', 0, 'mxc://localhost/newBig', NULL, NULL, 5000000, 'image/png', " + recent + "),"
                    + " ('u3', 0, 'mxc://localhost/oldSmall', NULL, NULL, 2000, 'image/png', " + old + "),"
                    + " ('u4', 0, 'mxc://localhost/emoji', 'e', 'kekw', 500000, 'image/gif', " + old + "),"
                    + " ('u5', 0, 'mxc://localhost/avatar', NULL, NULL, 400000, 'image/png', " + old + ")");
            s.execute("INSERT INTO puppet VALUES ('p', 'mxc://localhost/avatar')");
        }
        return db;
    }

    private static List<String> cached(Path db) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT mxc FROM discord_file ORDER BY mxc")) {
            while (rs.next()) out.add(rs.getString(1));
        }
        return out;
    }

    @Test
    void onlyOldBigAttachmentsGoAndLeaveTheBridgeCache() throws Exception {
        Path db = bridgeDb();
        assertEquals(List.of("mxc://localhost/oldBig"), MediaPrune.takeOldDiscordAttachments(db, Duration.ofDays(14), now));
        assertEquals(List.of("mxc://localhost/avatar", "mxc://localhost/emoji", "mxc://localhost/newBig",
                "mxc://localhost/oldSmall"), cached(db), "avatars, emoji, recent and small files stay");
        assertTrue(MediaPrune.takeOldDiscordAttachments(db, Duration.ofDays(14), now).isEmpty(), "nothing twice");
    }

    @Test
    void neverMeansNothingIsDeleted() throws Exception {
        Path db = bridgeDb();
        assertTrue(MediaPrune.takeOldDiscordAttachments(db, null, now).isEmpty());
        assertEquals(5, cached(db).size());
    }

    @Test
    void noBridgeDatabaseMeansNothingToDo() {
        assertTrue(MediaPrune.takeOldDiscordAttachments(dir.resolve("missing.db"), Duration.ofDays(14), now).isEmpty());
    }

    @Test
    void commandIsADeleteListCodeBlock() {
        assertEquals("media delete-list\n```\nmxc://localhost/a\nmxc://localhost/b\n```",
                MediaPrune.command(List.of("mxc://localhost/a", "mxc://localhost/b")));
    }

    @Test
    void remoteCacheCommandKeepsLocalMedia() {
        String c = MediaPrune.remoteCacheCommand(MediaPrune.REMOTE_CACHE_KEEP);
        assertEquals("media delete-range 30d --older-than", c);
        assertFalse(c.contains("local"), "never the flag that also deletes local media");
    }

    @Test
    void everyStartPrunesTheRemoteCacheAndOldDiscordAfterIt() {
        assertEquals(List.of("--execute", "media delete-range 30d --older-than"), MediaPrune.executeArguments(List.of()));
        assertEquals(List.of("--execute", "media delete-range 30d --older-than", "--execute",
                "media delete-list\n```\nmxc://localhost/a\n```"), MediaPrune.executeArguments(List.of("mxc://localhost/a")));
    }
}

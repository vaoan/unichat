package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import app.unichat.bridge.SessionFields;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;
import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Each cookie/token bridge's logins on this computer, with the values of the working ones ({@link SessionFields}), read
 * from the bridge's own SQLite database, read-only, for the vault to carry to the person's other computers.
 *
 * <p>A bridge whose database can't be read (not installed, locked, mid-upgrade, not a database) is left out of the
 * answer, never answered with no logins: an empty list would read as "every account here was removed". A database is
 * opened again only when it or its write-ahead log changed; the account states are looked at on every read.
 */
final class BridgeSessions {
    /** Opens a bridge's database; tests count the openings. */
    @FunctionalInterface
    interface Opener {
        Connection open(Path db) throws SQLException;
    }

    private static final String BRIDGEV2 = "SELECT id, metadata FROM user_login ORDER BY id";
    /** Legacy Discord's logins: a user with a token ({@link AccountCheck} asks the same). */
    static final String LEGACY_DISCORD =
            "SELECT dcid, discord_token FROM \"user\" WHERE discord_token IS NOT NULL AND discord_token <> '' ORDER BY dcid";

    /** What a database looked like when read: a change to either file means read again. */
    private record Stamp(long size, FileTime time, long walSize, @Nullable FileTime walTime) {}

    /** One login as the database has it: its values, empty when they can't be submitted. */
    private record Login(String account, Map<String, String> fields) {}

    private record Kept(Stamp stamp, List<Login> logins) {}

    private final Path dir;
    private final BridgeStates states;
    private final Opener opener;
    private final Consumer<String> log;
    private final Map<String, Kept> kept = new HashMap<>();
    /** The last failure said for each bridge (its exception's class), so one that lasts is said once. */
    private final Map<String, String> failing = new HashMap<>();

    /** @param dir the local server's folder, each bridge's database in its own folder there */
    BridgeSessions(Path dir, BridgeStates states) {
        this(dir, states, System.err::println, BridgeSessions::openReadOnly);
    }

    /** @param log where a failure is said: the bridge and the exception's class, never its message */
    BridgeSessions(Path dir, BridgeStates states, Consumer<String> log, Opener opener) {
        this.dir = dir;
        this.states = states;
        this.opener = opener;
        this.log = log;
    }

    /** The bridge's database, read-only: nothing here can write a bridge's state. */
    static Connection openReadOnly(Path db) throws SQLException {
        SQLiteConfig ro = new SQLiteConfig();
        ro.setReadOnly(true);
        return DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath(), ro.toProperties());
    }

    /**
     * Bridge → its logins, each with the values only while the bridge reports it {@code CONNECTED}; a bridge appears only
     * when its database was read.
     */
    synchronized Map<String, List<SharedSession>> read(Instant now) {
        Map<String, List<SharedSession>> out = new LinkedHashMap<>();
        for (String bridge : SessionFields.BRIDGES) {
            List<Login> logins = logins(bridge);
            if (logins == null) continue;
            List<SharedSession> sessions = new ArrayList<>();
            for (Login l : logins) {
                Map<String, String> fields = connected(bridge, l.account()) ? l.fields() : Map.of();
                sessions.add(new SharedSession(bridge, l.account(), now, false, fields));
            }
            out.put(bridge, List.copyOf(sessions));
        }
        return out;
    }

    private boolean connected(String bridge, String account) {
        return states.accounts(bridge).stream().anyMatch(s -> s.remoteId().equals(account) && s.event().equals("CONNECTED"));
    }

    /** The bridge's logins, from what was kept when its files haven't changed; null when it can't be read. */
    private @Nullable List<Login> logins(String bridge) {
        Path db = BridgeConfig.database(dir.resolve(bridge), bridge);
        try {
            Stamp stamp = stamp(db);
            if (stamp == null) {
                kept.remove(bridge);
                return null;
            }
            Kept before = kept.get(bridge);
            if (before != null && before.stamp().equals(stamp)) return before.logins();
            List<Login> logins = query(bridge, db);
            kept.put(bridge, new Kept(stamp, logins));
            failing.remove(bridge);
            return logins;
        } catch (IOException | SQLException e) {
            kept.remove(bridge);
            String why = e.getClass().getSimpleName();
            // Never the message: it could quote a value. And once while it lasts: every read would say it again.
            if (!why.equals(failing.put(bridge, why))) log.accept("Shared sessions: could not read " + bridge + "'s database: " + why);
            return null;
        }
    }

    private List<Login> query(String bridge, Path db) throws SQLException {
        boolean legacy = bridge.equals("discord");
        List<Login> out = new ArrayList<>();
        try (Connection c = opener.open(db);
             PreparedStatement q = legacy ? c.prepareStatement(LEGACY_DISCORD) : c.prepareStatement(BRIDGEV2);
             ResultSet r = q.executeQuery()) {
            while (r.next()) {
                String account = r.getString(1);
                String value = r.getString(2);
                if (account == null || account.isEmpty()) continue;
                String v = value == null ? "" : value;
                Map<String, String> fields = (legacy ? SessionFields.fromLegacyDiscordToken(v) : SessionFields.fromMetadata(bridge, v))
                        .orElse(Map.of());
                out.add(new Login(account, fields));
            }
        }
        return List.copyOf(out);
    }

    /** The database's and its write-ahead log's size and time; null when there's no database. */
    private static @Nullable Stamp stamp(Path db) throws IOException {
        if (!Files.isRegularFile(db)) return null;
        BasicFileAttributes a = Files.readAttributes(db, BasicFileAttributes.class);
        Path wal = db.resolveSibling(db.getFileName() + "-wal");
        try {
            BasicFileAttributes w = Files.readAttributes(wal, BasicFileAttributes.class);
            return new Stamp(a.size(), a.lastModifiedTime(), w.size(), w.lastModifiedTime());
        } catch (NoSuchFileException e) {
            return new Stamp(a.size(), a.lastModifiedTime(), -1, null);
        }
    }
}

package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Bridge databases as the bridges make them, in a server folder of the test's own ({@code <dir>/<bridge>/<bridge>.db}):
 * mautrix-go bridgev2's {@code 00-latest.sql} tables and legacy mautrix-discord v0.7.7's {@code "user"}. Every value a
 * test puts in is made up.
 */
final class BridgeDatabases {
    static final String TWITTER = "{\"cookies\":\"ct0=csrf1; auth_token=auth1\"}";
    static final String INSTAGRAM = "{\"cookies\":{\"sessionid\":\"s1\",\"csrftoken\":\"c1\",\"ds_user_id\":\"42\","
            + "\"mid\":\"m1\",\"ig_did\":\"d1\"}}";
    /** user-id.timestamp.hmac, the shape of a Discord user token; made up. */
    static final String DISCORD_TOKEN = "MTAwMDAwMDAwMDAwMDAwMDAw.Gabcde.abcdefghijklmnopqrstuvwxyz0123";

    private final Path dir;

    BridgeDatabases(Path dir) {
        this.dir = dir;
    }

    Path db(String bridge) {
        return BridgeConfig.database(dir.resolve(bridge), bridge);
    }

    /** A connection that can write, as the bridge's own. */
    Connection writer(String bridge) throws IOException, SQLException {
        Files.createDirectories(dir.resolve(bridge));
        return DriverManager.getConnection("jdbc:sqlite:" + db(bridge));
    }

    @SuppressFBWarnings(value = {"SQL_INJECTION_JDBC", "SQL_NONCONSTANT_STRING_PASSED_TO_EXECUTE"}, justification = "builds a fixture database with the test's own SQL")
    void sql(String bridge, String... sql) throws IOException, SQLException {
        try (Connection c = writer(bridge); Statement s = c.createStatement()) {
            for (String q : sql) s.execute(q);
        }
    }

    /** mautrix-go bridgev2's tables, as its 00-latest.sql makes them. */
    void bridgev2(String bridge) throws IOException, SQLException {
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

    static String insertLogin(String bridge, String id, String metadata) {
        return "INSERT INTO user_login (bridge_id, user_mxid, id, remote_name, metadata) VALUES ('" + bridge
                + "', '@yo:localhost', '" + id + "', 'Someone', '" + metadata + "')";
    }

    void login(String bridge, String id, String metadata) throws IOException, SQLException {
        sql(bridge, insertLogin(bridge, id, metadata));
    }

    /** Legacy mautrix-discord v0.7.7's "user" table (database/upgrades/00-latest-revision.sql). */
    void legacyDiscord(String dcid, String token) throws IOException, SQLException {
        sql("discord", """
                CREATE TABLE "user" (mxid TEXT PRIMARY KEY, dcid TEXT UNIQUE, discord_token TEXT, management_room TEXT,
                    space_room TEXT, dm_space_room TEXT, read_state_version INTEGER NOT NULL DEFAULT 0, heartbeat_session jsonb)""",
                "INSERT INTO \"user\" (mxid, dcid, discord_token) VALUES ('@yo:localhost', '" + dcid + "', '" + token + "')",
                "INSERT INTO \"user\" (mxid) VALUES ('@other:localhost')");
    }

    /** What the bridge reports about one of its accounts. */
    static void state(BridgeStates states, String bridge, String remoteId, String event) throws JsonProcessingException {
        states.record(bridge, new ObjectMapper().readTree("{\"state_event\":\"" + event + "\",\"remote_id\":\"" + remoteId + "\"}"), 1);
    }
}

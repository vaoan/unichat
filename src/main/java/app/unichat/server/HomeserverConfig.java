package app.unichat.server;

import app.unichat.support.SafeFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** tuwunel.toml for the personal server, rewritten on every start (nothing in it is edited by hand), and the double-puppet registration. */
final class HomeserverConfig {
    private HomeserverConfig() {}

    /** {@code dataDir}/tuwunel/tuwunel.toml, only the person's: the registration token in it creates accounts. */
    static void write(Path dataDir, int port, String domain, String registrationToken) throws IOException {
        Path hs = dataDir.resolve("tuwunel");
        Files.createDirectories(hs.resolve("db"));
        SafeFile.replace(hs.resolve("tuwunel.toml"), toml(dataDir, port, domain, registrationToken).getBytes(StandardCharsets.UTF_8), true);
    }

    /**
     * Lets bridges send what you write on your phone as you (written once, tokens must stay stable). Only the person's: its
     * as_token speaks as anyone on the server. One an older Unichat left readable is closed, tokens unchanged.
     */
    static void writeDoublePuppet(Path dataDir, String asToken, String domain) throws IOException {
        Path f = dataDir.resolve("appservices").resolve("doublepuppet.yaml");
        byte[] content = Files.exists(f) ? Files.readAllBytes(f) : """
                id: doublepuppet
                url:
                as_token: "%s"
                hs_token: "%s"
                sender_localpart: doublepuppet
                rate_limited: false
                namespaces:
                  users:
                    - regex: '@.*:%s'
                      exclusive: false
                """.formatted(asToken, ServerSecrets.random(48), domain).getBytes(StandardCharsets.UTF_8);
        SafeFile.replace(f, content, true);
    }

    static String toml(Path dataDir, int port, String domain, String registrationToken) {
        return String.format(Locale.ROOT, """
                # Written by Unichat on every start; edits are overwritten.
                # Flat names: tuwunel 2.x files them under tables ([global.cache], [global.rocksdb], ...) and reads each
                # flat one as its old spelling throughout 2.x (src/core/config, "legacy:"); one key spelled both ways is an
                # error, so never add a table's spelling of a key written here.
                [global]
                # A key it doesn't know stops it instead of a warning: dropped, allow_federation and address would fall back
                # to open defaults (federation on, every loopback address).
                error_on_unknown_config_opts = true
                server_name = %s
                database_path = %s
                address = ["127.0.0.1"]
                port = %d
                # Personal server: no federation, no presence (the main background load with many bridged contacts).
                allow_federation = false
                allow_local_presence = false
                allow_incoming_presence = false
                allow_outgoing_presence = false
                # Fixed resolvers: tuwunel won't start when /etc/resolv.conf lists a scoped IPv6 nameserver (macOS
                # adds fe80::1 on en0 on some networks); without federation it barely resolves anything anyway.
                dns_servers = ["1.1.1.1", "9.9.9.9"]
                # Only Unichat (which knows the token) creates accounts; the first one becomes server admin.
                allow_registration = true
                registration_token = %s
                new_user_displayname_suffix = ""
                appservice_dir = %s
                max_request_size = 104857600
                # Console commands passed at start (old Discord media cleanup) never stop the server if they fail.
                admin_execute_errors_ignore = true
                log = "info"
                # Caches for one person's server (tuwunel-example.toml, v1.9.4 and v2.1.1: the read cache defaults to 128 + 64 per CPU
                # core MB, the write buffers to 48 + 4 per core, and every table's own block cache and LRU is scaled by
                # cache_capacity_modifier, default 1.0). On a 10-core Mac the tables' caches alone allowed ~840 MB at 0.5
                # (`server memory-usage`: authchain 347, outlier PDUs 132, ...) and a 7.6 GB database filled them: tuwunel
                # sat at 611 MB, 432 of it RocksDB's. 0.1 caps them near 170 MB and the shared read cache at 64: caches fill
                # lazily, and a smaller one only means more disk reads, never a different result.
                cache_capacity_modifier = 0.1
                db_cache_capacity_mb = 64.0
                # The write buffers are scaled by the modifier too (the read cache isn't): 320 at 0.1 is 32 MB for every table
                # together. 32.0 left 3.2 MB, and RocksDB held each burst of writes until a flush ("Database Stalled").
                db_write_buffer_capacity_mb = 320.0
                # An extra: every column family flushes together (tuwunel-example.toml, v1.9.4 and v2.1.1: default false, "not intended for
                # users"). It doesn't cover what the manual write-ahead log hasn't flushed yet: the protection is not killing
                # tuwunel (Unichat asks it to end and waits) and stopping it before the disk fills. Killed after a full disk it
                # lost writes it had answered: https://github.com/matrix-construct/tuwunel/issues/649
                rocksdb_atomic_flush = true
                """, str(domain), str(dataDir.resolve("tuwunel").resolve("db").toString()), port,
                str(registrationToken), str(dataDir.resolve("appservices").toString()));
    }

    /** TOML basic string. */
    private static String str(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}

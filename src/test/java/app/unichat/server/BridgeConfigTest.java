package app.unichat.server;

import app.unichat.Present;
import app.unichat.bridge.BridgePorts;
import app.unichat.bridge.ChatLimits;
import app.unichat.support.Os;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class BridgeConfigTest {
    private static final String V2 = """
            network:
                some_network_key: 1
            homeserver:
                address: http://example.localhost:8008
            appservice:
                address: http://localhost:29318
                bot:
                    username: whatsappbot
            bridge:
                permissions:
                    example.com: user
            database:
                type: postgres
            backfill:
                enabled: false
            """;

    private static final String LEGACY = """
            homeserver:
                address: http://example.localhost:8008
            appservice:
                database:
                    type: postgres
            bridge:
                backfill:
                    forward_limits:
                        initial:
                            dm: 0
            """;

    private static BridgeConfig.Settings settings(String bridge) {
        return new BridgeConfig.Settings(bridge, 29318, "localhost", "@yo:localhost", "http://127.0.0.1:8008",
                Path.of("/data/" + bridge), "dp-token", "123", "hash");
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void megabridgeGetsSqliteBackfillAndDoublePuppet() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings("signal"));
        assertEquals("http://127.0.0.1:8008", c.at("/homeserver/address").asText());
        assertEquals("localhost", c.at("/homeserver/domain").asText());
        assertEquals("http://127.0.0.1:29318", c.at("/appservice/address").asText());
        assertEquals("127.0.0.1", c.at("/appservice/hostname").asText()); // NOPMD: AvoidUsingHardCodedIP, what the config says
        assertEquals(29318, c.at("/appservice/port").asInt());
        assertEquals("signal", c.at("/appservice/id").asText());
        assertEquals("signalbot", c.at("/appservice/bot/username").asText());
        assertEquals("signal_{{.}}", c.at("/appservice/username_template").asText());
        assertEquals("!signal", c.at("/bridge/command_prefix").asText());
        assertEquals("sqlite3-fk-wal", c.at("/database/type").asText());
        assertSqlite(Path.of("/data/signal/signal.db"), c.at("/database/uri").asText());
        assertEquals("admin", c.at("/bridge/permissions").get("@yo:localhost").asText());
        assertEquals("user", c.at("/bridge/permissions/localhost").asText());
        assertEquals("relay", c.at("/bridge/permissions").get("*").asText());
        assertFalse(c.at("/bridge/permissions").has("example.com"), "example permissions replaced");
        assertFalse(c.at("/encryption/allow").asBoolean(true));
        assertEquals("as_token:dp-token", c.at("/double_puppet/secrets/localhost").asText());
        assertTrue(c.at("/backfill/enabled").asBoolean());
        assertEquals(50, c.at("/backfill/max_initial_messages").asInt());
        assertEquals(500, c.at("/backfill/max_catchup_messages").asInt());
        assertEquals("stdout", c.at("/logging/writers/0/type").asText(), "logs go through Unichat's redactor");
        assertEquals(1, c.at("/logging/writers").size());
        assertEquals("warn", c.at("/logging/min_level").asText());
        assertEquals(1, c.at("/network/some_network_key").asInt(), "network keys untouched");
    }

    @Test
    void bridgesSayWhetherEachMessageReachedTheNetwork() throws Exception {
        ObjectNode v2 = BridgeConfig.apply(BridgeConfig.read(V2), settings("telegram"));
        assertTrue(v2.at("/matrix/message_status_events").asBoolean());
        assertTrue(v2.at("/matrix/message_error_notices").asBoolean(), "the notice says why, in any client");
        ObjectNode legacy = BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord"));
        assertTrue(legacy.at("/bridge/message_status_events").asBoolean());
        assertTrue(legacy.at("/bridge/message_error_notices").asBoolean());
    }

    @Test
    void whatsappSyncsArchivedChats() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings("whatsapp"));
        assertEquals("u.archived", c.at("/network/archive_tag").asText());
        assertEquals(200, c.at("/network/history_sync/max_initial_conversations").asInt());
        assertFalse(c.at("/bridge/tag_only_on_create").asBoolean(true));
        assertFalse(c.at("/network/enable_status_broadcast").asBoolean(true), "no Status stories chat");
        JsonNode tags = c.at("/bridge/only_bridge_tags");
        assertEquals("[\"m.favourite\",\"m.lowpriority\",\"u.archived\"]", tags.toString());
    }

    /**
     * A chat pinned on the phone is tagged with the tag Unichat reads as the network's pin ({@code m.favourite}, never
     * the person's favourite: matrix/RoomPreferences). Not Unichat's own {@code u.pinned}: an unpin tags "" and the
     * bridge's TagRoom then takes off only m.favourite and m.lowpriority, so a u.pinned would stay on for good.
     */
    @Test
    void aPinOnTheNetworkIsTaggedWithTheTagUnichatReadsAsThePin() throws Exception {
        for (String bridge : List.of("whatsapp", "twitter")) {
            ObjectNode c = BridgeConfig.read(V2);
            ((ObjectNode) c.get("network")).putNull("pinned_tag"); // a template that left pins out
            BridgeConfig.apply(c, settings(bridge));
            assertEquals("m.favourite", c.at("/network/pinned_tag").asText(), bridge);
        }
    }

    /**
     * bridgev2 tags a room only at its creation by default: a pin made on the phone later never came, and an unpin never
     * took it off. Every bridge that tags pins keeps them coming, with the pin among the tags it may put.
     */
    @Test
    void pinsAndUnpinsOnTheNetworkKeepComing() throws Exception {
        for (String bridge : List.of("whatsapp", "telegram", "twitter")) {
            ObjectNode c = BridgeConfig.read(V2);
            ((ObjectNode) c.get("bridge")).put("tag_only_on_create", true).putArray("only_bridge_tags");
            BridgeConfig.apply(c, settings(bridge));
            assertFalse(c.at("/bridge/tag_only_on_create").asBoolean(true), bridge);
            assertTrue(c.at("/bridge/only_bridge_tags").toString().contains("\"m.favourite\""), bridge);
        }
        ObjectNode telegram = BridgeConfig.apply(BridgeConfig.read(V2), settings("telegram"));
        assertTrue(telegram.at("/network/pinned_tag").isMissingNode(), "Telegram has no such key: its pin is m.favourite");
        ObjectNode signal = BridgeConfig.apply(BridgeConfig.read(V2), settings("signal"));
        assertTrue(signal.at("/bridge/tag_only_on_create").isMissingNode(), "a bridge that tags no pins is left as it is");
    }

    /**
     * Upstream bridgev2 drops the first pin of a chat whose room was made unpinned; native/patches/mautrix-go fixes it,
     * and only Unichat's builds carry it: natives.yml's plan fails when a bridge in {@code NATIVES_GO_PATCHED} gets none.
     * Every bridge whose tags follow the network is in that list, and every one there comes from Unichat's builds on
     * every platform, or on the Mac its first pins would still never come.
     */
    @Test
    void aBridgeWhoseTagsFollowTheNetworkCarriesTheFirstPinPatch() throws Exception {
        Manifest m = Manifest.bundled();
        List<String> patched = setting("NATIVES_GO_PATCHED");
        for (String bridge : m.bridges().keySet()) {
            if ("discord".equals(bridge)) continue; // legacy, not bridgev2
            ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings(bridge));
            boolean follows = !c.at("/bridge/tag_only_on_create").asBoolean(true);
            if (follows) assertTrue(patched.contains(bridge), bridge + "'s tags follow the network: in NATIVES_GO_PATCHED");
        }
        for (String bridge : patched) {
            for (Platform p : Platform.values()) {
                assertTrue(m.version(Present.of(m.bridge(bridge)), p).contains("+natives-"), bridge + " on " + p);
            }
        }
        assertTrue(Files.isRegularFile(Path.of("native/patches/mautrix-go/v0.34.0/room-first-tag.patch")));
    }

    private static List<String> setting(String key) throws IOException {
        String line = Files.readAllLines(Path.of("src/main/resources/app/unichat/server/versions.env")).stream()
                .filter(l -> l.startsWith(key + "=")).findFirst().orElse(key + "=");
        return Arrays.stream(line.substring(key.length() + 1).split(",")).map(String::strip)
                .filter(b -> !b.isEmpty()).toList();
    }

    @Test
    void telegramGetsApiKeysAndStickersAsTheyAre() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings("telegram"));
        assertEquals(123, c.at("/network/api_id").asInt());
        assertEquals("hash", c.at("/network/api_hash").asText());
        // Lottie as it is (its JSON): Unichat draws it and makes it a WebP where it's going. "gif" needs the bridge to find
        // LottieConverter on its PATH, and without it the .tgs came anyway, unlabelled.
        assertEquals("disable", c.at("/network/animated_sticker/target").asText());
        // Video stickers as they are: the bridge made each a GIF of 5-9 MB in 2-3 s (still labelled video/webm), and a
        // GIF forwarded to Discord can't become the animated WebP the WebM would, transparency and all.
        assertFalse(c.at("/network/animated_sticker/convert_from_webm").asBoolean(true));
    }

    /**
     * The device a Telegram login makes is named for Unichat and this computer, on every system: Telegram's notice of a
     * new login said "mautrix-telegram" (2026-12-30, the person's Windows PC), which names neither.
     */
    @Test
    void telegramNamesItsDeviceForUnichatAndThisComputer() throws Exception {
        BridgeConfig.Settings named = telegramOf("Portátil de Ana");
        assertEquals("Unichat (Portátil de Ana)", BridgeConfig.apply(BridgeConfig.read(V2), named).at("/network/device_info/device_model").asText());
        assertEquals("Unichat", BridgeConfig.apply(BridgeConfig.read(V2), settings("telegram")).at("/network/device_info/device_model").asText(),
                "no name known: Unichat alone");
        BridgeConfig.Settings longName = telegramOf("x".repeat(200));
        assertTrue(BridgeConfig.apply(BridgeConfig.read(V2), longName).at("/network/device_info/device_model").asText().length() <= 64);
        assertTrue(BridgeConfig.apply(BridgeConfig.read(V2), settings("signal")).at("/network/device_info").isMissingNode(), "Telegram's alone");
    }

    /** Telegram's settings on a computer named {@code computer}. */
    private static BridgeConfig.Settings telegramOf(String computer) {
        BridgeConfig.Settings b = settings("telegram");
        return new BridgeConfig.Settings(b.bridge(), b.port(), b.domain(), b.adminUserId(), b.homeserverUrl(), b.dir(),
                b.doublePuppetToken(), b.telegramApiId(), b.telegramApiHash(), null, ChatLimits.NONE, computer);
    }

    /** A long name with an emoji where it's cut keeps whole characters (never half of one). */
    @Test
    void aLongComputerNameIsCutBetweenWholeCharacters() {
        String name = "x".repeat(53) + "😀" + "y".repeat(10);
        String model = BridgeConfig.deviceModel(name);
        assertTrue(model.length() <= BridgeConfig.DEVICE_MODEL_MAX, model);
        assertTrue(model.endsWith(")"), model);
        assertTrue(model.codePoints().noneMatch(c -> Character.isSurrogate((char) c) && c <= 0xFFFF), "no half character: " + model);
    }

    @Test
    void instagramRunsInInstagramMode() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings("instagram"));
        assertEquals("instagram", c.at("/network/mode").asText());
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void legacyLayoutForDiscord() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord"));
        assertEquals("sqlite3-fk-wal", c.at("/appservice/database/type").asText());
        assertSqlite(Path.of("/data/discord/discord.db"), c.at("/appservice/database/uri").asText());
        assertEquals("discord_{{.}}", c.at("/bridge/username_template").asText());
        assertEquals("as_token:dp-token", c.at("/bridge/login_shared_secret_map/localhost").asText());
        assertEquals(50, c.at("/bridge/backfill/forward_limits/initial/dm").asInt());
        assertEquals(1, c.at("/bridge/backfill/forward_limits/initial/channel").asInt(), "a new channel shows its last message");
        assertEquals(0, c.at("/bridge/backfill/forward_limits/missed/channel").asInt(), "no catch-up per channel on start");
        assertEquals(500, c.at("/bridge/backfill/forward_limits/missed/dm").asInt());
        assertFalse(c.has("database"), "no bridgev2 keys on the legacy layout");
    }

    @Test
    void discordGetsLottieStickersAsTheyAre() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord"));
        // From v0.7.8 a Lottie sticker never goes by direct media: the bridge converts it with its target (webp by
        // default, which needs LottieConverter and ffmpeg's WebP encoder on its PATH, neither there). As it is, its JSON,
        // Unichat draws it (codec/LottieStickers), as Telegram's.
        assertEquals("disable", c.at("/bridge/animated_sticker/target").asText());
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void homeserverConfigIsLocalOnlyWithTokenRegistration() {
        String toml = HomeserverConfig.toml(Path.of("/srv/u"), 8008, "localhost", "tok\"en\\x");
        assertTrue(toml.contains("server_name = \"localhost\""));
        assertTrue(toml.contains("address = [\"127.0.0.1\"]"));
        assertTrue(toml.contains("allow_federation = false"));
        assertTrue(toml.contains("dns_servers = [\"1.1.1.1\", \"9.9.9.9\"]"), "never reads /etc/resolv.conf");
        assertTrue(toml.contains("registration_token = \"tok\\\"en\\\\x\""), "a quote and a backslash (Windows' paths) escaped: " + toml);
        assertEquals(Path.of("/srv/u", "appservices"), Path.of(tomlString(toml, "appservice_dir")));
        assertEquals(Path.of("/srv/u", "tuwunel", "db"), Path.of(tomlString(toml, "database_path")));
    }

    /**
     * {@code uri} is SQLite's address of {@code db}: a {@code file:} URI whose path, decoded as SQLite decodes it
     * ({@code %HH}), is the database's, followed by Unichat's one option and nothing else.
     */
    private static void assertSqlite(Path db, String uri) throws URISyntaxException {
        URI u = new URI(uri);
        assertEquals("file", u.getScheme(), uri);
        assertEquals("_txlock=immediate", u.getRawQuery(), uri);
        assertNull(u.getRawFragment(), uri);
        assertEquals(db.toAbsolutePath(), Path.of(new URI("file", u.getAuthority(), u.getPath(), null, null)), uri);
    }

    /**
     * A data folder with a space, a %, a # or a ? in its name: unescaped, SQLite read the %25 as a %, cut the path at the
     * ? (the options) or the # (the end), and the bridge opened another database or none. Windows' names can't hold a ?.
     */
    @Test
    void aFolderWithUriCharactersInItsNameIsAddressedAsItIs(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve(Os.windows() ? "Ana María 100%25 #1" : "Ana María 100%25 #1?x=y").resolve("signal");
        BridgeConfig.Settings s = new BridgeConfig.Settings("signal", 29318, "localhost", "@yo:localhost", "http://127.0.0.1:8008",
                dir, "dp-token", "123", "hash");
        assertSqlite(dir.resolve("signal.db"), BridgeConfig.apply(BridgeConfig.read(V2), s).at("/database/uri").asText());
        BridgeConfig.Settings legacy = new BridgeConfig.Settings("discord", 29334, "localhost", "@yo:localhost", "http://127.0.0.1:8008",
                dir, "dp-token", "123", "hash");
        assertSqlite(dir.resolve("discord.db"), BridgeConfig.apply(BridgeConfig.read(LEGACY), legacy).at("/appservice/database/uri").asText());
    }

    /** Windows' forms, checked on any system: a drive and a share, with what a person's name may hold. */
    @Test
    void windowsPathsBecomeSqliteAddressesWithForwardSlashes() {
        assertEquals("file:///C:/Users/Ana%20Mar%C3%ADa/100%25%20%231/signal.db",
                BridgeConfig.sqliteAddress("C:\\Users\\Ana María\\100% #1\\signal.db", '\\'));
        assertEquals("file:////server/share/u/signal.db", BridgeConfig.sqliteAddress("\\\\server\\share\\u\\signal.db", '\\'),
                "a share: an empty authority, its two slashes in the path");
        assertEquals("file:///data/a%3Fb/signal.db", BridgeConfig.sqliteAddress("/data/a?b/signal.db", '/'));
    }

    /** native/setup-mac.sh (the stack without the app, on a Mac) addresses a bridge's database as the app does. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "bash runs the repo's own function, the path its argument ($1), not code")
    @Test
    void theMacScriptAddressesADatabaseAsTheAppDoes() throws Exception {
        assumeTrue(!Os.windows(), "setup-mac.sh is a Mac's bash script");
        String script = Files.readString(Path.of("native/setup-mac.sh"));
        assertTrue(script.contains("export DB_URI=\"$(sqlite_uri \"$BD/$b.db\")?_txlock=immediate\""), "the bridges' address goes through sqlite_uri");
        String function = script.substring(script.indexOf("sqlite_uri() {"), script.indexOf("\n}\n", script.indexOf("sqlite_uri() {")) + 3);
        String path = "/Users/ana/Ana María 100% #1?x=y/signal.db";
        Process bash = new ProcessBuilder("bash", "-c", function + "sqlite_uri \"$1\"", "bash", path).redirectErrorStream(true).start(); // lgtm[java/relative-path-command] bash from PATH, as setup-mac.sh is run
        bash.getOutputStream().close();
        String said = new String(bash.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, bash.waitFor(), said);
        assertEquals(BridgeConfig.sqliteAddress(path, '/'), said);
    }

    /** The value of {@code key}, a TOML basic string, as tuwunel reads it (its backslashes and quotes unescaped). */
    private static String tomlString(String toml, String key) {
        String line = toml.lines().filter(l -> l.startsWith(key + " = \"")).findFirst().orElseThrow(() -> new AssertionError(key + ": " + toml));
        String quoted = line.substring(key.length() + 4, line.length() - 1);
        StringBuilder value = new StringBuilder();
        int i = 0;
        while (i < quoted.length()) {
            int from = quoted.charAt(i) == '\\' ? i + 1 : i; // an escape: the character after it
            value.append(quoted.charAt(from));
            i = from + 1;
        }
        return value.toString();
    }

    private static final String TELEGRAM = V2.replace("    some_network_key: 1\n", """
                some_network_key: 1
                sync:
                    update_limit: 100
                    create_limit: 15
                    login_sync_limit: 15
                    direct_chats: true
            """);

    @Test
    void telegramCreatesMoreChats() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(TELEGRAM), settings("telegram"));
        assertEquals(100, c.at("/network/sync/create_limit").asInt());
        assertEquals(100, c.at("/network/sync/login_sync_limit").asInt());
        assertEquals(100, c.at("/network/sync/update_limit").asInt());
    }

    /**
     * The bridge walks at most {@code update_limit} dialogs (its default 100) and creates rooms for {@code create_limit} of
     * them: with only {@code create_limit} raised, a limit above 100 did nothing.
     */
    @Test
    void telegramsUpdateLimitFollowsItsCreateLimit() throws Exception {
        String template = TELEGRAM.replace("update_limit: 100", "update_limit: 50");
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(template), settings("telegram"));
        assertEquals(BridgePorts.TELEGRAM_CREATE_LIMIT, c.at("/network/sync/create_limit").asInt());
        assertEquals(BridgePorts.TELEGRAM_CREATE_LIMIT, c.at("/network/sync/update_limit").asInt());
    }

    private static BridgeConfig.Settings settings(String bridge, ChatLimits limits) {
        return new BridgeConfig.Settings(bridge, 29318, "localhost", "@yo:localhost", "http://127.0.0.1:8008",
                Path.of("/data/" + bridge), "dp-token", "123", "hash", null, limits, "");
    }

    private static ChatLimits telegramExtra(int extra) { return new ChatLimits(extra, 0, false, false, false); }

    private static ChatLimits discordExtra(int extra) { return new ChatLimits(0, extra, false, false, false); }

    private static final ChatLimits LINKEDIN_ALL = new ChatLimits(0, 0, true, false, false);
    private static final ChatLimits GMESSAGES_ONCE = new ChatLimits(0, 0, false, true, false);
    private static final ChatLimits INSTAGRAM_ONCE = new ChatLimits(0, 0, false, false, true);

    private static final String DISCORD = LEGACY.replace("bridge:\n", "bridge:\n    startup_private_channel_create_limit: 5\n");

    private static final String LINKEDIN = V2.replace("    some_network_key: 1\n", """
                some_network_key: 1
                sync:
                    update_limit: 0
                    create_limit: 10
            """);

    private static String gmessages(int count) {
        return V2.replace("    some_network_key: 1\n", "    some_network_key: 1\n    initial_chat_sync_count: " + count + "\n");
    }

    private static String instagram(int batches) {
        return V2.replace("    some_network_key: 1\n", """
                some_network_key: 1
                thread_backfill:
                    enabled: true
                    batch_count: \
            """ + batches + "\n");
    }

    @Test
    void telegramsExtraRaisesBothLimits() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(TELEGRAM), settings("telegram", telegramExtra(200)));
        assertEquals(300, c.at("/network/sync/create_limit").asInt());
        assertEquals(300, c.at("/network/sync/update_limit").asInt());
        assertEquals(100, c.at("/network/sync/login_sync_limit").asInt(), "a new login still brings its first 100 at once");
    }

    @Test
    void discordsPrivateChannelLimitIsFiftyPlusWhatWasAsked() throws Exception {
        assertEquals(50, BridgeConfig.apply(BridgeConfig.read(DISCORD), settings("discord", discordExtra(0)))
                .at("/bridge/startup_private_channel_create_limit").asInt());
        assertEquals(150, BridgeConfig.apply(BridgeConfig.read(DISCORD), settings("discord", discordExtra(100)))
                .at("/bridge/startup_private_channel_create_limit").asInt());
    }

    @Test
    void linkedInCreatesEveryChatOnceAskedFor() throws Exception {
        assertEquals(0, BridgeConfig.apply(BridgeConfig.read(LINKEDIN), settings("linkedin", LINKEDIN_ALL))
                .at("/network/sync/create_limit").asInt(), "0 is no limit");
        assertEquals(10, BridgeConfig.apply(BridgeConfig.read(LINKEDIN), settings("linkedin", ChatLimits.NONE))
                .at("/network/sync/create_limit").asInt());
    }

    /**
     * Google Messages asks the phone for its chats at every start, and Instagram walks Meta's inbox: each only for the step
     * that set it. Once cleared, the next rewrite puts the bridge's own value back over the one the step wrote.
     */
    @Test
    void oneShotLimitsApplyOnlyWhileSet() throws Exception {
        assertEquals(ChatLimits.GMESSAGES_ALL, BridgeConfig.apply(BridgeConfig.read(gmessages(25)), settings("gmessages", GMESSAGES_ONCE))
                .at("/network/initial_chat_sync_count").asInt());
        assertEquals(25, BridgeConfig.apply(BridgeConfig.read(gmessages(25)), settings("gmessages", ChatLimits.NONE))
                .at("/network/initial_chat_sync_count").asInt(), "the template's value untouched");
        assertEquals(25, BridgeConfig.apply(BridgeConfig.read(gmessages(ChatLimits.GMESSAGES_ALL)), settings("gmessages", ChatLimits.NONE))
                .at("/network/initial_chat_sync_count").asInt(), "the step's 500 doesn't stay for every start after it");
        assertEquals(ChatLimits.INSTAGRAM_PAGES, BridgeConfig.apply(BridgeConfig.read(instagram(0)), settings("instagram", INSTAGRAM_ONCE))
                .at("/network/thread_backfill/batch_count").asInt());
        assertEquals(0, BridgeConfig.apply(BridgeConfig.read(instagram(ChatLimits.INSTAGRAM_PAGES)), settings("instagram", ChatLimits.NONE))
                .at("/network/thread_backfill/batch_count").asInt());
    }

    /** The template's -1 walks the whole inbox at every new login: what Meta flags. A new login brings its first page only. */
    @Test
    void instagramWalksNoInboxPagesByDefault() throws Exception {
        assertEquals(0, BridgeConfig.apply(BridgeConfig.read(instagram(-1)), settings("instagram"))
                .at("/network/thread_backfill/batch_count").asInt());
    }

    @Test
    void aMissingLimitKeyIsReported() throws Exception {
        assertEquals(List.of("/bridge/startup_private_channel_create_limit"), BridgeConfig.missingLimitKeys(BridgeConfig.read(LEGACY), "discord"));
        assertEquals(List.of(), BridgeConfig.missingLimitKeys(BridgeConfig.read(DISCORD), "discord"));
        assertEquals(List.of("/network/sync/create_limit", "/network/sync/update_limit"),
                BridgeConfig.missingLimitKeys(BridgeConfig.read(V2), "telegram"));
        assertEquals(List.of(), BridgeConfig.missingLimitKeys(BridgeConfig.read(TELEGRAM), "telegram"));
        assertEquals(List.of(), BridgeConfig.missingLimitKeys(BridgeConfig.read(LINKEDIN), "linkedin"));
        assertEquals(List.of("/network/initial_chat_sync_count"), BridgeConfig.missingLimitKeys(BridgeConfig.read(V2), "gmessages"));
        assertEquals(List.of(), BridgeConfig.missingLimitKeys(BridgeConfig.read(instagram(0)), "instagram"));
        assertEquals(List.of(), BridgeConfig.missingLimitKeys(BridgeConfig.read(V2), "twitter"), "a bridge with no limit needs none");
    }

    @Test
    void discordCreatesMoreDms() throws Exception {
        String legacy = LEGACY.replace("bridge:\n", "bridge:\n    startup_private_channel_create_limit: 5\n");
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(legacy), settings("discord"));
        assertEquals(50, c.at("/bridge/startup_private_channel_create_limit").asInt());
    }

    @Test
    void whatsappSyncs200Conversations() throws Exception {
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), settings("whatsapp"));
        assertEquals(200, c.at("/network/history_sync/max_initial_conversations").asInt());
    }

    @Test
    void mediaStaysOnTheNetworkUntilOpened() throws Exception {
        ObjectNode v2 = BridgeConfig.read(V2 + """
                direct_media:
                    enabled: false
                    server_name: discord-media.example.com
                    server_key: ed25519 AAAA generated
                """);
        BridgeConfig.apply(v2, settings("telegram"));
        assertTrue(v2.at("/direct_media/enabled").asBoolean());
        assertEquals("media-telegram.localhost", v2.at("/direct_media/server_name").asText());
        assertEquals("ed25519 AAAA generated", v2.at("/direct_media/server_key").asText(), "the bridge's own key is kept");

        ObjectNode legacy = BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord"));
        assertTrue(legacy.at("/bridge/direct_media/enabled").asBoolean());
        assertEquals("media-discord.localhost", legacy.at("/bridge/direct_media/server_name").asText());
    }

    @Test
    void googleMessagesKeepsItsMediaOnTheServer() throws Exception {
        // Its connector had no direct media before v0.2612.0: with it on, the bridge stopped at every start ("does not support it").
        ObjectNode c = BridgeConfig.read(V2 + """
                direct_media:
                    enabled: true
                    server_name: media-gmessages.localhost
                """);
        BridgeConfig.apply(c, settings("gmessages"));
        assertFalse(c.at("/direct_media/enabled").asBoolean());
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void bridgesReportTheirStateToUnichat() throws Exception {
        BridgeConfig.Settings with = new BridgeConfig.Settings("whatsapp", 29318, "localhost", "@yo:localhost",
                "http://127.0.0.1:8008", Path.of("/data/whatsapp"), "dp", null, null, "http://127.0.0.1:5000/status/whatsapp", ChatLimits.NONE, "");
        ObjectNode c = BridgeConfig.apply(BridgeConfig.read(V2), with);
        assertEquals("http://127.0.0.1:5000/status/whatsapp", c.at("/homeserver/status_endpoint").asText());
        ObjectNode legacy = BridgeConfig.apply(BridgeConfig.read(LEGACY), new BridgeConfig.Settings("discord", 29334,
                "localhost", "@yo:localhost", "http://127.0.0.1:8008", Path.of("/data/discord"), "dp", null, null,
                "http://127.0.0.1:5000/status/discord", ChatLimits.NONE, ""));
        assertEquals("http://127.0.0.1:5000/status/discord", legacy.at("/homeserver/status_endpoint").asText());
        assertTrue(BridgeConfig.apply(BridgeConfig.read(V2), settings("signal")).at("/homeserver/status_endpoint").isNull());
    }

    @Test
    void aMistypedKeyIsNotInvented() throws Exception {
        ObjectNode c = BridgeConfig.read(V2);
        assertFalse(BridgeConfig.setExisting(c, "/network/sync/create_limitt", 100));
        assertTrue(c.at("/network/sync").isMissingNode(), "nothing created for a key the bridge doesn't have");
    }

    /**
     * Written beside and renamed over, never truncated in place: a crash or a full disk mid-write left an empty config.yaml.
     * A hard link to the old file shows it: rewritten in place, the link would see the new text.
     */
    @Test
    void theConfigIsReplacedWholeNeverRewrittenInPlace(@TempDir Path dir) throws Exception {
        Path config = Files.writeString(dir.resolve("config.yaml"), V2);
        Path before = Files.createLink(dir.resolve("before.yaml"), config);
        BridgeConfig.rewrite(config, settings("whatsapp"));
        assertEquals(V2, Files.readString(before));
        assertTrue(Files.readString(config).contains("127.0.0.1:8008"));
        assertFalse(Files.exists(dir.resolve("config.yaml.tmp")));
    }

    @Test
    void bridgesLogWarningsByDefault() throws Exception {
        assertEquals("warn", BridgeConfig.apply(BridgeConfig.read(V2), settings("signal")).at("/logging/min_level").asText());
        assertEquals("warn", BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord")).at("/logging/min_level").asText());
    }

    @Test
    void theFlagBringsInfoBack() throws Throwable {
        withFlag("info", () -> {
            assertEquals("info", BridgeConfig.apply(BridgeConfig.read(V2), settings("signal")).at("/logging/min_level").asText());
            assertEquals("info", BridgeConfig.apply(BridgeConfig.read(LEGACY), settings("discord")).at("/logging/min_level").asText());
        });
    }

    @Test
    void aFlagThatIsNoLevelFallsBackToWarn() throws Throwable {
        withFlag("loud", () ->
                assertEquals("warn", BridgeConfig.apply(BridgeConfig.read(V2), settings("signal")).at("/logging/min_level").asText()));
    }

    private static void withFlag(String value, org.junit.jupiter.api.function.Executable body) throws Throwable {
        String before = System.getProperty("unichat.bridgeLogs");
        System.setProperty("unichat.bridgeLogs", value);
        try {
            body.execute();
        } finally {
            if (before == null) System.clearProperty("unichat.bridgeLogs");
            else System.setProperty("unichat.bridgeLogs", before);
        }
    }

    /** One place says where a bridge's database is: its config, the account check, the session keeper and the prunes read it. */
    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void aBridgesDatabaseIsItsNameInItsFolder() {
        assertEquals(Path.of("/data/signal/signal.db"), BridgeConfig.database(Path.of("/data/signal"), "signal"));
    }
}

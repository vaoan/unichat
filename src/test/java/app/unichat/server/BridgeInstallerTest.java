package app.unichat.server;

import app.unichat.Present;
import app.unichat.bridge.ChatLimits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A bridge's setup, with a child JVM in place of the bridge: portable on macOS and Windows. */
class BridgeInstallerTest {
    private static final Manifest MANIFEST = Manifest.parse("""
            TUWUNEL_VERSION=1
            whatsapp=mautrix/whatsapp@v1:mautrix-whatsapp
            telegram=mautrix/telegram@v1:mautrix-telegram
            discord=mautrix/discord@v1:mautrix-discord
            gmessages=mautrix/gmessages@v1:mautrix-gmessages
            instagram=mautrix/meta@v1:mautrix-meta
            """);
    private static final BridgeInstaller.TelegramApi KEYS = new BridgeInstaller.TelegramApi("12345", "abc");

    @TempDir
    Path dir;
    private BinaryStore store;

    @BeforeEach
    void marksTheBridgesInstalled() throws Exception {
        store = new BinaryStore(dir.resolve("bin"), Platform.MAC_ARM64, c -> "http://127.0.0.1:1/nothing-here", c -> null);
        Files.createDirectories(dir.resolve("appservices"));
        Path anything = Files.writeString(dir.resolve("anything"), "x");
        for (String b : List.of("whatsapp", "telegram", "discord", "gmessages", "instagram")) store.installBundled(b, anything, "v1");
    }

    private BridgeInstaller installer(String mode) {
        String java = ProcessHandle.current().info().command().orElse("java");
        return new BridgeInstaller(dir, store, MANIFEST,
                b -> List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), mode),
                key -> null, Duration.ZERO, () -> "Mi Portátil");
    }

    private List<String> calls(String bridge) throws IOException {
        return Files.readAllLines(dir.resolve(bridge).resolve("calls.txt"));
    }

    @Test
    void generatesConfigAndRegistrationAndHandsThemToTheServer() throws Exception {
        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });

        assertEquals(List.of("-e -c config.yaml", "-g -c config.yaml -r registration.yaml"), calls("whatsapp"));
        var config = BridgeConfig.read(Files.readString(dir.resolve("whatsapp/config.yaml")));
        assertEquals(LocalServer.URL, config.at("/homeserver/address").asText());
        assertEquals("localhost", config.at("/homeserver/domain").asText());
        assertEquals("as_token: fake\n", Files.readString(dir.resolve("appservices/whatsapp.yaml")));
    }

    @Test
    void anExistingConfigKeepsWhatTheBridgeWroteAndIsRewritten() throws Exception {
        BridgeInstaller installer = installer("bridge");
        installer.prepare("whatsapp", "dp-token", "http://127.0.0.1:9/one", null, m -> { });
        Files.delete(dir.resolve("appservices/whatsapp.yaml"));

        installer.prepare("whatsapp", "dp-token", "http://127.0.0.1:9/two", null, m -> { });

        assertEquals(2, calls("whatsapp").size(), "no setup process the second time");
        assertTrue(Files.readString(dir.resolve("whatsapp/config.yaml")).contains("http://127.0.0.1:9/two"));
        assertTrue(Files.exists(dir.resolve("appservices/whatsapp.yaml")));
    }

    @Test
    void aLegacyBridgeFillsAnEmptyConfigAndItsLogFileGoes() throws Exception {
        installer("bridge").prepare("discord", "dp-token", "http://127.0.0.1:9/status/discord", null, m -> { });

        assertEquals(List.of("-c config.yaml", "-g -c config.yaml -r registration.yaml"), calls("discord"));
        assertEquals(LocalServer.URL, BridgeConfig.read(Files.readString(dir.resolve("discord/config.yaml"))).at("/homeserver/address").asText());
        assertFalse(Files.exists(dir.resolve("discord/logs")), "it was written unfiltered");
    }

    /**
     * On Windows several bridges can't put a new config in place of their own: the tokens and secrets they made stayed in
     * a file beside it, and they stopped at every start ("as_token not configured").
     */
    @Test
    void aBridgeThatCantSaveItsConfigGetsWhatItMadeAllTheSame() throws Exception {
        installer("stuck-bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });

        var config = BridgeConfig.read(Files.readString(dir.resolve("whatsapp/config.yaml")));
        assertEquals("made", config.at("/appservice/as_token").asText());
        assertEquals("made-too", config.at("/appservice/hs_token").asText());
        assertEquals("made-once", config.at("/provisioning/shared_secret").asText(), "a secret it makes once is kept");
        assertEquals(LocalServer.URL, config.at("/homeserver/address").asText());
        assertEquals("as_token: made\nhs_token: made-too\n", Files.readString(dir.resolve("appservices/whatsapp.yaml")));
        assertEquals(List.of(), unsaved("whatsapp"), "nothing is left beside the config");
    }

    /**
     * Its config held for a moment by another process as {@code -g} saved it (2026-12-30, the person's Windows PC on its
     * first start of 1.5.2: facebook, instagram, linkedin and discord failed setup with exit 22 and no registration, then
     * came back by themselves): {@code -g} is tried again, and the setup goes on.
     */
    @Test
    void aRegistrationThatCouldntBeWrittenForAMomentIsTriedAgain() throws Exception {
        installer("busy-bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });
        assertEquals(2, calls("whatsapp").stream().filter(c -> c.startsWith("-g")).count(), calls("whatsapp").toString());
        assertTrue(Files.exists(dir.resolve("appservices/whatsapp.yaml")));
    }

    @Test
    void aLegacyBridgeThatCantSaveItsConfigIsFilledAllTheSame() throws Exception {
        installer("stuck-bridge").prepare("discord", "dp-token", "http://127.0.0.1:9/status/discord", null, m -> { });

        var config = BridgeConfig.read(Files.readString(dir.resolve("discord/config.yaml")));
        assertEquals(50, config.at("/bridge/startup_private_channel_create_limit").asInt(), "its own keys are there to be set");
        assertEquals("made", config.at("/appservice/as_token").asText());
        assertEquals(List.of(), unsaved("discord"));
    }

    /** A computer where the setup already failed that way: a registration, a config without its tokens. */
    @Test
    void aConfigLeftWithoutItsTokensTakesTheRegistrations() throws Exception {
        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });
        Path config = dir.resolve("whatsapp/config.yaml");
        var without = BridgeConfig.read(Files.readString(config));
        BridgeConfig.obj(without, "/appservice").remove("as_token");
        Files.write(config, BridgeConfig.YAML.writeValueAsBytes(without));

        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });

        assertEquals("fake", BridgeConfig.read(Files.readString(config)).at("/appservice/as_token").asText());
        assertEquals(2, calls("whatsapp").size(), "with the registration it has: no setup process");
    }

    @Test
    void aConfigAStartCouldntSaveIsTakenInAtTheNextSetup() throws Exception {
        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });
        var newer = BridgeConfig.read(Files.readString(dir.resolve("whatsapp/config.yaml")));
        BridgeConfig.obj(newer, "/network").put("a_new_default", 7);
        Files.write(dir.resolve("whatsapp/mautrix-config-42.yaml"), BridgeConfig.YAML.writeValueAsBytes(newer));

        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });

        assertEquals(7, BridgeConfig.read(Files.readString(dir.resolve("whatsapp/config.yaml"))).at("/network/a_new_default").asInt());
        assertEquals(List.of(), unsaved("whatsapp"));
    }

    /** Windows: a bridge is told not to save its config, which it can't there; elsewhere it's started as always. */
    @Test
    void onWindowsABridgeIsStartedWithoutSavingItsConfig() {
        Path program = Path.of("bin", "whatsapp");
        assertEquals(List.of(program.toString(), "-n", "-c", "config.yaml"), LocalServer.bridgeCommand(program, true));
        assertEquals(List.of(program.toString(), "-c", "config.yaml"), LocalServer.bridgeCommand(program, false));
    }

    private List<String> unsaved(String bridge) throws IOException {
        List<String> left = new ArrayList<>();
        try (var files = Files.newDirectoryStream(dir.resolve(bridge), "mautrix-config-*")) {
            files.forEach(p -> left.add(p.toString()));
        }
        return left;
    }

    /** The config and the registration hold the bridge's as_token and hs_token: only the person reads them. */
    @Test
    void theBridgesSecretsAreOnlyTheOwners() throws Exception {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        installer("bridge").prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });
        for (String f : List.of("whatsapp/config.yaml", "whatsapp/registration.yaml", "appservices/whatsapp.yaml")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve(f))), f);
        }
    }

    @Test
    void aSetupFailureSaysItsLastLine() {
        IOException e = assertThrows(IOException.class, () -> installer("broken-bridge").prepare("whatsapp", "t", "u", null, m -> { }));
        assertTrue(Present.of(e.getMessage()).endsWith("no pudo prepararse: no database here"), e.getMessage());
    }

    @Test
    void aLegacyBridgeThatWritesNoConfigIsAnError() {
        IOException e = assertThrows(IOException.class, () -> installer("broken-bridge").prepare("discord", "t", "u", null, m -> { }));
        assertEquals("discord no generó su configuración", e.getMessage());
    }

    @Test
    void theChatLimitsSavedReachTheConfig() throws Exception {
        Map<String, String> saved = Map.of("olderChats.discord.extra", "50");
        String jvm = ProcessHandle.current().info().command().orElse("java");
        new BridgeInstaller(dir, store, MANIFEST,
                b -> List.of(jvm, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "bridge"), saved::get)
                .prepare("discord", "dp-token", "http://127.0.0.1:9/status/discord", null, m -> { });
        var config = BridgeConfig.read(Files.readString(dir.resolve("discord/config.yaml")));
        assertEquals(100, config.at("/bridge/startup_private_channel_create_limit").asInt());
    }

    /** The one-shot limits a quit left set are cleared at launch (BridgeLauncher.prepareAtLaunch): the launch config asks for neither. */
    @Test
    void aOneShotLimitLeftByAQuitIsGoneFromTheLaunchConfig() throws Exception {
        Map<String, String> saved = new HashMap<>(Map.of("olderChats.gmessages.once", "true", "olderChats.instagram.once", "true"));
        ChatLimits.clearOneShots(saved::remove);
        String jvm = ProcessHandle.current().info().command().orElse("java");
        BridgeInstaller installer = new BridgeInstaller(dir, store, MANIFEST,
                b -> List.of(jvm, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "bridge"), saved::get);
        installer.prepare("gmessages", "dp-token", "http://127.0.0.1:9/status/gmessages", null, m -> { });
        installer.prepare("instagram", "dp-token", "http://127.0.0.1:9/status/instagram", null, m -> { });
        assertEquals(25, BridgeConfig.read(Files.readString(dir.resolve("gmessages/config.yaml"))).at("/network/initial_chat_sync_count").asInt());
        assertEquals(0, BridgeConfig.read(Files.readString(dir.resolve("instagram/config.yaml"))).at("/network/thread_backfill/batch_count").asInt());
    }

    @Test
    void telegramTakesTheKeysItIsGiven() throws Exception {
        installer("bridge").prepare("telegram", "dp-token", "http://127.0.0.1:9/status/telegram", KEYS, m -> { });
        String config = Files.readString(dir.resolve("telegram/config.yaml"));
        assertTrue(config.contains("12345") && config.contains("abc"), "the keys reach its config");
    }

    @Test
    void telegramsDeviceIsNamedForThisComputerAndNoOtherBridgeAsksItsName() throws Exception {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        String java = ProcessHandle.current().info().command().orElse("java");
        BridgeInstaller installer = new BridgeInstaller(dir, store, MANIFEST,
                b -> List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "bridge"),
                key -> null, Duration.ZERO, () -> {
                    asked.incrementAndGet();
                    return "Mi Portátil";
                });
        installer.prepare("whatsapp", "dp-token", "http://127.0.0.1:9/status/whatsapp", null, m -> { });
        assertEquals(0, asked.get(), "only Telegram shows it");
        installer.prepare("telegram", "dp-token", "http://127.0.0.1:9/status/telegram", KEYS, m -> { });
        assertEquals("Unichat (Mi Portátil)",
                BridgeConfig.read(Files.readString(dir.resolve("telegram/config.yaml"))).at("/network/device_info/device_model").asText());
    }

    @Test
    void telegramWithoutKeysIsAnError() {
        IOException e = assertThrows(IOException.class, () -> installer("bridge").prepare("telegram", "t", "u", null, m -> { }));
        assertTrue(Present.of(e.getMessage()).contains("api_id"), e.getMessage());
        assertFalse(Files.exists(dir.resolve("appservices/telegram.yaml")));
    }

    @Test
    void aBridgeWithNoPinnedVersionIsAnError() {
        assertThrows(IOException.class, () -> installer("bridge").prepare("signal", "t", "u", null, m -> { }));
    }

    @Test
    void whatIsMissingIsDownloadedFirst() throws Exception {
        Files.delete(store.path("whatsapp"));
        List<String> progress = new ArrayList<>();
        assertThrows(IOException.class, () -> installer("bridge").prepare("whatsapp", "t", "u", null, progress::add), "nothing to download from here");
        assertEquals(List.of("Descargando el puente de whatsapp…"), progress);
        assertFalse(Files.exists(dir.resolve("whatsapp")), "nothing else happens until it's there");
    }
}

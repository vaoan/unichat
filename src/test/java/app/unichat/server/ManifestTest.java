package app.unichat.server;

import app.unichat.Present;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManifestTest {
    @Test
    void parsesBridgesAndServerVersion() {
        Manifest m = Manifest.parse("""
                # comment
                whatsapp=mautrix/whatsapp@v0.2610.0:mautrix-whatsapp

                instagram=mautrix/meta@v0.2607.0:mautrix-instagram
                TUWUNEL_VERSION=v1.9.4
                """);
        Manifest.Component wa = Present.of(m.bridge("whatsapp"));
        assertEquals("mautrix/whatsapp", wa.repo());
        assertEquals("v0.2610.0", wa.tag());
        assertEquals("mautrix-whatsapp-darwin-arm64", wa.asset(Platform.MAC_ARM64));
        assertEquals("https://github.com/mautrix/meta/releases/download/v0.2607.0", Present.of(m.bridge("instagram")).releaseUrl());
        assertEquals("mautrix-instagram-darwin-arm64", Present.of(m.bridge("instagram")).asset(Platform.MAC_ARM64));
        assertEquals("v1.9.4", m.tuwunelVersion());
        assertNull(m.bridge("signal"));
        assertEquals(2, m.bridges().size());
    }

    @Test
    void windowsTakesTheBridgesUnichatBuildsExceptTheUnbuiltOnes() {
        Manifest m = Manifest.parse("""
                whatsapp=mautrix/whatsapp@v0.2610.0:mautrix-whatsapp
                signal=mautrix/signal@v0.2610.0:mautrix-signal
                NATIVES=vaoan/unichat@natives-3
                NATIVES_UNBUILT=signal
                """);
        Manifest.Component wa = Present.of(m.bridge("whatsapp"));
        assertEquals("https://github.com/mautrix/whatsapp/releases/download/v0.2610.0", m.releaseUrl(wa, Platform.MAC_ARM64));
        assertEquals("https://github.com/vaoan/unichat/releases/download/natives-3", m.releaseUrl(wa, Platform.WINDOWS_AMD64));
        assertEquals("mautrix-whatsapp-windows-amd64", wa.asset(Platform.WINDOWS_AMD64));
        assertTrue(m.builds("signal", Platform.MAC_ARM64));
        assertFalse(m.builds("signal", Platform.WINDOWS_AMD64));
        assertTrue(m.builds("whatsapp", Platform.WINDOWS_AMD64));
        assertFalse(m.builds("matrix", Platform.MAC_ARM64), "not in the manifest");
    }

    @Test
    void aBridgeBuiltByUnichatComesFromNativesOnEveryPlatform() {
        Manifest m = Manifest.parse("""
                whatsapp=mautrix/whatsapp@v0.2610.0:mautrix-whatsapp
                twitter=mautrix/twitter@8d47b077e0e943d94e2c2c2fcda62f864ef781c1:mautrix-twitter
                discord=mautrix/discord@v0.7.7:mautrix-discord
                NATIVES=vaoan/unichat@natives-3
                NATIVES_ALL=twitter, discord
                """);
        String natives = "https://github.com/vaoan/unichat/releases/download/natives-3";
        for (String b : new String[]{"twitter", "discord"}) {
            for (Platform p : Platform.values()) {
                assertEquals(natives, m.releaseUrl(Present.of(m.bridge(b)), p), b + " on " + p);
                assertTrue(m.builds(b, p), b + " on " + p);
            }
        }
        Manifest.Component wa = Present.of(m.bridge("whatsapp"));
        assertEquals("https://github.com/mautrix/whatsapp/releases/download/v0.2610.0", m.releaseUrl(wa, Platform.MAC_ARM64));
        assertEquals(natives, m.releaseUrl(wa, Platform.WINDOWS_AMD64));
        assertEquals("vaoan/unichat@natives-3/mautrix-discord-darwin-arm64",
                m.pinKey(Present.of(m.bridge("discord")), Platform.MAC_ARM64));
    }

    @Test
    void aBridgePinnedToACommitKeepsItsAssetNameAndVersion() {
        String sha = "8d47b077e0e943d94e2c2c2fcda62f864ef781c1";
        Manifest m = Manifest.parse("twitter=mautrix/twitter@" + sha + ":mautrix-twitter\nNATIVES=vaoan/unichat@natives-3\n"
                + "NATIVES_ALL=twitter\n");
        Manifest.Component x = Present.of(m.bridge("twitter"));
        assertEquals("mautrix/twitter", x.repo());
        assertEquals(sha, x.tag());
        assertEquals("mautrix-twitter-darwin-arm64", x.asset(Platform.MAC_ARM64));
        assertEquals(sha + "+natives-3", m.version(x, Platform.MAC_ARM64));
    }

    @Test
    void aBridgeFromUnichatsBuildIsInstalledAgainWhenNativesMoves() {
        // Discord stays v0.7.7 while its patch changes: the official v0.7.7 (or natives-1's) must not count as installed.
        String versions = """
                whatsapp=mautrix/whatsapp@v0.2610.0:mautrix-whatsapp
                discord=mautrix/discord@v0.7.7:mautrix-discord
                NATIVES=vaoan/unichat@natives-2
                NATIVES_ALL=discord
                """;
        Manifest m = Manifest.parse(versions);
        assertEquals("v0.7.7+natives-2", m.version(Present.of(m.bridge("discord")), Platform.MAC_ARM64));
        assertEquals("v0.7.7+natives-2", m.version(Present.of(m.bridge("discord")), Platform.WINDOWS_AMD64));
        assertEquals("v0.2610.0", m.version(Present.of(m.bridge("whatsapp")), Platform.MAC_ARM64), "an official build keeps its tag");
        assertEquals("v0.2610.0+natives-2", m.version(Present.of(m.bridge("whatsapp")), Platform.WINDOWS_AMD64));
        Manifest next = Manifest.parse(versions.replace("natives-2", "natives-3"));
        assertNotEquals(m.version(Present.of(m.bridge("discord")), Platform.MAC_ARM64), next.version(Present.of(next.bridge("discord")), Platform.MAC_ARM64));
        Manifest none = Manifest.parse("discord=mautrix/discord@v0.7.7:mautrix-discord\nNATIVES_ALL=discord\n");
        assertEquals("v0.7.7", none.version(Present.of(none.bridge("discord")), Platform.MAC_ARM64), "no natives release: no \"v0.7.7+\"");
        assertNull(none.releaseUrl(Present.of(none.bridge("discord")), Platform.MAC_ARM64));
        Manifest server = Manifest.parse("TUWUNEL_VERSION=v1.9.4\nNATIVES=vaoan/unichat@natives-2\n");
        assertEquals("v1.9.4", server.version(server.tuwunel(), Platform.MAC_ARM64),
                "the homeserver keeps its version, as the copy from the package writes it");
    }

    /**
     * Unichat's release with what it builds itself, as {@code versions.env}'s {@code NATIVES=<owner/repo>@<tag>} names it:
     * built here from the file, not asked of the manifest it checks.
     */
    private static String natives() throws IOException {
        String line = Files.readAllLines(Path.of("src/main/resources/app/unichat/server/versions.env")).stream()
                .filter(l -> l.startsWith("NATIVES=")).findFirst().orElseThrow();
        String release = line.substring("NATIVES=".length()).strip();
        int at = release.indexOf('@');
        return "https://github.com/" + release.substring(0, at) + "/releases/download/" + release.substring(at + 1);
    }

    @Test
    void theBundledManifestNamesUnichatsOwnRelease() {
        Manifest m = Manifest.bundled();
        assertTrue(Present.of(m.releaseUrl(m.tuwunel(), Platform.MAC_ARM64)).startsWith("https://github.com/vaoan/unichat/releases/download/natives-"));
    }

    @Test
    void theHomeserverAlwaysComesFromUnichatsOwnRelease() throws IOException {
        Manifest m = Manifest.bundled();
        assertEquals(natives(), m.releaseUrl(m.tuwunel(), Platform.MAC_ARM64));
        assertEquals(natives(), m.releaseUrl(m.tuwunel(), Platform.WINDOWS_AMD64));
        assertEquals("tuwunel-darwin-arm64", m.tuwunel().asset(Platform.MAC_ARM64));
    }

    @Test
    void rejectsMalformedLines() {
        assertThrows(IllegalArgumentException.class, () -> Manifest.parse("whatsapp=mautrix/whatsapp:v1"));
    }

    @Test
    void bundledManifestCoversEveryNetworkBridge() {
        Manifest m = Manifest.bundled();
        for (String b : new String[]{"whatsapp", "telegram", "signal", "instagram", "facebook", "discord", "slack",
                "gmessages", "twitter", "linkedin"}) {
            assertNotNull(m.bridge(b), b);
        }
    }

    @Test
    void pinsAreKeyedByReleaseAndAssetSoAVersionBumpNeedsANewOne() {
        String versions = """
                whatsapp=mautrix/whatsapp@v0.2610.0:mautrix-whatsapp
                TUWUNEL_VERSION=v1.9.4
                NATIVES=vaoan/unichat@natives-3
                """;
        String sums = """
                # pinned
                aaa111  mautrix/whatsapp@v0.2610.0/mautrix-whatsapp-darwin-arm64
                bbb222  vaoan/unichat@natives-3/mautrix-whatsapp-windows-amd64
                ccc333  vaoan/unichat@natives-3/tuwunel-darwin-arm64
                """;
        Manifest m = Manifest.parse(versions, sums);
        Manifest.Component wa = Present.of(m.bridge("whatsapp"));
        assertEquals("mautrix/whatsapp@v0.2610.0/mautrix-whatsapp-darwin-arm64", m.pinKey(wa, Platform.MAC_ARM64));
        assertEquals("aaa111", m.sha256(wa, Platform.MAC_ARM64));
        assertEquals("bbb222", m.sha256(wa, Platform.WINDOWS_AMD64));
        assertEquals("ccc333", m.sha256(m.tuwunel(), Platform.MAC_ARM64));
        assertNull(m.sha256(m.tuwunel(), Platform.WINDOWS_AMD64));
        Manifest bumped = Manifest.parse(versions.replace("v0.2610.0", "v0.2611.0"), sums);
        assertNull(bumped.sha256(Present.of(bumped.bridge("whatsapp")), Platform.MAC_ARM64), "the old version's pin doesn't count");
        assertNull(Manifest.parse(versions).sha256(wa, Platform.MAC_ARM64), "nothing pinned");
    }

    @Test
    void everyPinIsAFileTheBundledManifestCanInstall() throws IOException {
        // sha256sums.txt and versions.env agree both ways: bumping versions.env without running native/pin-hashes.sh
        // fails here, not on the person's machine, and so does a pin left from an older release or version.
        Manifest m = Manifest.bundled();
        Set<String> installable = new TreeSet<>();
        for (Platform p : Platform.values()) {
            installable.add(m.pinKey(m.tuwunel(), p));
            for (Manifest.Component c : m.bridges().values()) {
                if (m.builds(c.name(), p)) installable.add(m.pinKey(c, p));
            }
        }
        try (InputStream in = Objects.requireNonNull(Manifest.class.getResourceAsStream("sha256sums.txt"))) {
            Map<String, String> sums = Manifest.parseSha256Sums(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(installable, new TreeSet<>(sums.keySet()), "run native/pin-hashes.sh: it writes sha256sums.txt for versions.env");
            sums.forEach((key, sha) -> assertTrue(sha.matches("[0-9a-f]{64}"), key + ": " + sha));
        }
    }

    @Test
    void aBridgeWithPatchesComesFromUnichatsBuildOnEveryPlatform() throws IOException {
        // A bridge with native/patches/<bridge>/ in mautrix's own release on the Mac would run there without them
        // (Discord's ping and resume patches, WhatsApp's "Load older chats", Messenger's redirect).
        Manifest m = Manifest.bundled();
        List<String> patched;
        try (Stream<Path> dirs = Files.list(Path.of("native/patches"))) {
            patched = dirs.map(d -> d.toFile().getName()).filter(b -> m.bridge(b) != null).sorted().toList();
        }
        assertEquals(List.of("discord", "facebook", "telegram", "whatsapp"), patched);
        for (String b : patched) {
            for (Platform p : Platform.values()) {
                if (m.builds(b, p)) assertEquals(natives(), m.releaseUrl(Present.of(m.bridge(b)), p), b + " on " + p);
            }
            Manifest.Component c = Present.of(m.bridge(b));
            assertNotEquals(c.tag(), m.version(c, Platform.MAC_ARM64), b + ": recorded as Unichat's build, not mautrix's");
        }
    }

    @Test
    void sha256SumsAcceptBothFormats() {
        Map<String, String> sums = Manifest.parseSha256Sums("""
                aaa111  mautrix-whatsapp-amd64
                bbb222 *mautrix-whatsapp-darwin-arm64
                """);
        assertEquals("aaa111", sums.get("mautrix-whatsapp-amd64"));
        assertEquals("bbb222", sums.get("mautrix-whatsapp-darwin-arm64"));
    }
}

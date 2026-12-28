package app.unichat.server;

import app.unichat.api.BridgeReleases.Installed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which bridges the release check asks about: those installed in the server's bin, with their upstream repository. */
class InstalledBridgesTest {
    @TempDir
    Path bin;

    private static final Manifest MANIFEST = Manifest.parse("""
            whatsapp=mautrix/whatsapp@v0.2612.0:mautrix-whatsapp
            signal=mautrix/signal@v0.2612.0:mautrix-signal
            facebook=mautrix/meta@v0.2612.0:mautrix-meta
            TUWUNEL_VERSION=v1.9.4
            NATIVES=vaoan/unichat@natives-7
            """);

    @Test
    void onlyTheBridgesWithAVersionRecordedAreInstalled() throws IOException {
        Files.writeString(bin.resolve("whatsapp.version"), "v0.2612.0+natives-7\n");
        Files.writeString(bin.resolve("facebook.version"), "v0.2610.0");
        Files.writeString(bin.resolve("tuwunel.version"), "v1.9.4");
        assertEquals(List.of(new Installed("whatsapp", "mautrix/whatsapp", "v0.2612.0+natives-7"),
                new Installed("facebook", "mautrix/meta", "v0.2612.0")), InstalledBridges.in(bin, MANIFEST),
                "the upstream repository, whoever built it; the homeserver isn't a bridge");
    }

    @Test
    void aBridgeOlderThanThisUnichatsPinIsWhatItWillRunNext() throws IOException {
        // an unused bridge's binary stays as it was until it starts, when Unichat installs its pin: no newer release is out
        Files.writeString(bin.resolve("signal.version"), "v0.2610.0");
        assertEquals(List.of(new Installed("signal", "mautrix/signal", "v0.2612.0")), InstalledBridges.in(bin, MANIFEST));
    }

    @Test
    void aBridgeAtOrPastThePinKeepsWhatItRecorded() throws IOException {
        Files.writeString(bin.resolve("signal.version"), "v0.2612.0+natives-7");
        Files.writeString(bin.resolve("facebook.version"), "v0.2701.0");
        assertEquals(List.of(new Installed("signal", "mautrix/signal", "v0.2612.0+natives-7"),
                new Installed("facebook", "mautrix/meta", "v0.2701.0")), InstalledBridges.in(bin, MANIFEST));
    }

    @Test
    void anEmptyOrOversizedRecordIsNone() throws IOException {
        Files.writeString(bin.resolve("whatsapp.version"), "  \n");
        Files.writeString(bin.resolve("signal.version"), "v".repeat(10_000));
        Files.createDirectory(bin.resolve("facebook.version"));
        assertEquals(List.of(), InstalledBridges.in(bin, MANIFEST));
    }

    @Test
    void everyRepositoryABridgeCanComeFromIsAskedAboutOnce() {
        List<String> repos = InstalledBridges.repos();
        assertEquals(repos.stream().distinct().toList(), repos);
        assertTrue(repos.contains("mautrix/meta") && repos.contains("mautrix/whatsapp") && !repos.contains("vaoan/unichat"), repos.toString());
    }

    @Test
    void theBundledManifestsBridgesAllHaveARepository() {
        Manifest m = Manifest.bundled();
        for (Manifest.Component c : m.bridges().values()) assertEquals(2, c.repo().split("/").length, c.toString());
    }
}

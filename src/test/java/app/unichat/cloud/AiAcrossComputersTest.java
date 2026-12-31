package app.unichat.cloud;

import app.unichat.api.StyleCorrection;
import app.unichat.assist.WritingStyle;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the AI learned on each computer reaches the other, merged: the corrections learned from on both stand on both,
 * and forgetting them on one forgets them on every computer. The pending ones travel too, and whichever computer learns
 * from one first uses it up on all of them: nothing is learned twice.
 */
class AiAcrossComputersTest {
    private static final String MAC = "0ac3d8a5-67fb-4ff0-961d-aa7c9beb8d65";
    private static final String PC = "e5e73dd8-169c-4545-b39b-1e4f92a489b0";

    @TempDir Path dir;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;

    @BeforeEach
    void keep() {
        VaultParts.accountOpens = false;
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void putBack() {
        VaultParts.accountOpens = true;
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    /** What the app hands the cloud, over this computer's own style. */
    private CloudInputs.Kept kept(WritingStyle style, String name) {
        return app.unichat.CloudKept.of(new app.unichat.service.MockChatService(), app.unichat.service.WindowStates.inMemory(), style,
            new app.unichat.model.MediaLibrary(dir.resolve(name + "-library.json")), dir.resolve(name + "-copies"));
    }

    private static List<String> sent(WritingStyle s) {
        return s.examples("none", 10).stream().map(StyleCorrection::sent).sorted().toList();
    }

    @Test
    void eachComputersLearnedCorrectionsStandOnBothAndForgettingTravels() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WritingStyle macStyle = WritingStyle.in(dir.resolve("mac-style"));
            WritingStyle pcStyle = WritingStyle.in(dir.resolve("pc-style"));
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Vault.Created made = Vault.create(dav, MAC, "Mac");
            Vault.Computer pcWay = Vault.addComputer(dav, made.vk(), PC, "PC"); // the corrections hold messages: only in the vault
            VaultComputer mac = new VaultComputer(cloud, dir, MAC, false, kept(macStyle, "mac")).opened(made.info(), made.computer());
            VaultComputer pc = new VaultComputer(cloud, dir, PC, false, kept(pcStyle, "pc")).opened(made.info(), pcWay);
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            macStyle.addCorrection("hola", "Hola!");
            macStyle.used(macStyle.pending().subList(0, 1));
            pcStyle.addCorrection("adios", "Adiós.");
            pcStyle.used(pcStyle.pending().subList(0, 1));
            pcStyle.addCorrection("luego", "Luego te digo"); // pending: learned from on the PC alone
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertNull(mac.round().error());
            assertEquals(List.of("Adiós.", "Hola!", "Luego te digo"), sent(macStyle), "the PC's pending one is on the Mac too");
            assertEquals(List.of("Adiós.", "Hola!", "Luego te digo"), sent(pcStyle));
            assertEquals(1, macStyle.pendingCount());

            macStyle.forget();
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertEquals(List.of(), sent(pcStyle), "forgotten on the Mac: forgotten on the PC, the pending ones too");
            assertTrue(macStyle.text().isEmpty());
        }
    }

    @Test
    void aCorrectionMadeWhereTheAiIsOffIsLearnedOnTheOtherOnceAndUsedUpOnBoth() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WritingStyle macStyle = WritingStyle.in(dir.resolve("mac-style"));
            WritingStyle pcStyle = WritingStyle.in(dir.resolve("pc-style"));
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Vault.Created made = Vault.create(dav, MAC, "Mac");
            Vault.Computer pcWay = Vault.addComputer(dav, made.vk(), PC, "PC");
            VaultComputer mac = new VaultComputer(cloud, dir, MAC, false, kept(macStyle, "mac")).opened(made.info(), made.computer());
            VaultComputer pc = new VaultComputer(cloud, dir, PC, false, kept(pcStyle, "pc")).opened(made.info(), pcWay);
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            macStyle.addCorrection(new StyleCorrection("nos vemos", "Nos vemos!!", "¿mañana?", "!room-on-the-mac"));
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertEquals(List.of(new StyleCorrection("nos vemos", "Nos vemos!!", "¿mañana?", "!room-on-the-mac")), pcStyle.pending(),
                "made on the Mac, waiting to be learned on the PC");

            pcStyle.used(pcStyle.pending().subList(0, 1)); // the PC's AI learned from it
            assertNull(pc.round().error());
            assertNull(mac.round().error());
            assertEquals(0, macStyle.pendingCount(), "learned on the PC: nothing left for the Mac to learn again");
            assertEquals(List.of("Nos vemos!!"), sent(macStyle), "kept on the Mac as learned, once");
            assertEquals(List.of("Nos vemos!!"), sent(pcStyle));

            int puts = cloud.puts.get();
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertNull(mac.round().error());
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    @Test
    void oneLearnedElsewhereWhileItWaitedHereIsNeverLearnedHere() {
        WritingStyle here = WritingStyle.in(dir.resolve("here"));
        here.addCorrection("vale", "Vale, perfecto");
        here.addCorrection("ok", "Okey");
        List<StyleCorrection> began = here.pending(); // a learning here began with both
        String key = here.pendingEntries().keySet().iterator().next();
        Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> came = new java.util.HashMap<>();
        came.put(key, here.pendingEntries().get(key));
        assertTrue(here.adoptLearned(came), "learned on another computer");
        assertEquals(1, here.pendingCount(), "no longer waiting here");
        here.used(began); // and ends after it came
        assertEquals(0, here.pendingCount());
        assertEquals(2, here.examples("none", 10).size(), "each kept once as learned, never twice");
    }
}

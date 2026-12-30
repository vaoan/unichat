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
 * and forgetting them on one forgets them on every computer. The pending ones stay where they were made.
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
            macStyle.used(1);
            pcStyle.addCorrection("adios", "Adiós.");
            pcStyle.used(1);
            pcStyle.addCorrection("luego", "Luego te digo"); // pending: learned from on the PC alone
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertNull(mac.round().error());
            assertEquals(List.of("Adiós.", "Hola!"), sent(macStyle));
            assertEquals(List.of("Adiós.", "Hola!", "Luego te digo"), sent(pcStyle));
            assertEquals(0, macStyle.pendingCount(), "the PC's pending one stays there");

            macStyle.forget();
            assertNull(mac.round().error());
            assertNull(pc.round().error());
            assertEquals(List.of("Luego te digo"), sent(pcStyle), "forgotten on the Mac: forgotten on the PC (its pending one stays)");
            assertTrue(macStyle.text().isEmpty());
        }
    }
}

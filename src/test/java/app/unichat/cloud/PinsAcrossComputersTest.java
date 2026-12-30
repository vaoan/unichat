package app.unichat.cloud;

import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pinned messages through an open vault, merged per chat and message: a pin made on one computer and another taken
 * away on the other both stand on each, and the same message pinned on both is one pin.
 */
class PinsAcrossComputersTest {
    private static final String DESK = "1b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";
    private static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";

    @TempDir Path dir;
    private FakeDav cloud;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;

    @BeforeEach
    void start() throws Exception {
        VaultParts.accountOpens = false;
        cloud = new FakeDav("u", "p");
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void stop() {
        VaultParts.accountOpens = true;
        cloud.close();
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    private static String pin(String id, long sent, String preview, long pinned) {
        return "{\"id\":\"" + id + "\",\"sender\":\"Ana\",\"preview\":\"" + preview + "\",\"sentAt\":" + sent + ",\"pinnedAt\":" + pinned + "}";
    }

    @Test
    void aPinMadeOnOneAndAnotherTakenAwayOnTheOtherBothStand() throws Exception {
        WebDav dav = new WebDav(cloud.url(), "u", "p");
        Vault.Created made = Vault.create(dav, DESK, "Escritorio");
        Vault.Computer laptopWay = Vault.addComputer(dav, made.vk(), LAPTOP, "Portátil");
        VaultComputer desk = new VaultComputer(cloud, dir, DESK).opened(made.info(), made.computer())
            .write("pinned-messages.json", "{\"telegram:1\":[" + pin("$a", 1, "uno", 10) + "," + pin("$b", 2, "dos", 11) + "]}");
        VaultComputer laptop = new VaultComputer(cloud, dir, LAPTOP).opened(made.info(), laptopWay);
        assertNull(desk.round().error());
        assertNull(laptop.round().error());
        assertTrue(app.unichat.Present.of(laptop.read("pinned-messages.json")).contains("$b"), "the desk's pins reached the laptop");

        desk.write("pinned-messages.json", "{\"telegram:1\":[" + pin("$c", 3, "tres", 20) + "," + pin("$a", 1, "uno", 10) + "," // pinned
            + pin("$b", 2, "dos", 11) + "]}");
        laptop.write("pinned-messages.json", "{\"telegram:1\":[" + pin("$a2", 1, "uno", 10) + "]}"); // "dos" taken away there
        assertNull(desk.round().error());
        assertNull(laptop.round().error()); // the laptop's file is the newer: the desk's pin isn't its to undo
        assertNull(desk.round().error());
        for (VaultComputer c : java.util.List.of(desk, laptop)) {
            String pins = app.unichat.Present.of(c.read("pinned-messages.json"));
            assertTrue(pins.contains("tres"), "the desk's new pin: " + pins);
            assertFalse(pins.contains("dos"), "the laptop's unpin: " + pins);
            assertEquals(1, pins.split("uno", -1).length - 1, "one message pinned, known on each computer by when and what: " + pins);
        }
    }
}

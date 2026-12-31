package app.unichat.cloud;

import app.unichat.api.CloudSync;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * With an account, the cloud is connected from the start: its first round took 8 minutes on the person's PC, and until
 * it ended the status said OFF, so Ajustes told them they weren't connected (2026-12-31).
 */
class CloudFirstRoundTest {
    private static final String DESK = "5c0f3e1a-7b2d-4e9f-8a6c-2d1e0f3b4a59";

    @TempDir Path dir;
    private FakeDav account;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;
    private final CountDownLatch letGo = new CountDownLatch(1);
    private VaultComputer desk;

    @BeforeEach
    void start() throws Exception {
        account = new FakeDav("u", "p");
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
        desk = new VaultComputer(account, dir, DESK);
    }

    @AfterEach
    void stop() throws Exception {
        letGo.countDown(); // nothing waits past the test
        desk.cloud.syncNow().get();
        account.close();
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    @Test
    void anAccountIsConnectedAndCheckedBeforeItsFirstRoundEnds() throws Exception {
        assertChecking(desk.cloud.status(), "before any round");
        CountDownLatch there = new CountDownLatch(1);
        account.arrived.put(Vault.INFO, there);
        account.holdReadOnce.put(Vault.INFO, letGo);
        CompletableFuture<CloudSync.Status> first = desk.cloud.syncNow();
        there.await(); // the round is reading the account
        assertChecking(desk.cloud.status(), "while its first round reads the account");
        letGo.countDown();
        CloudSync.Status done = first.get();
        assertTrue(done.connected());
        assertNotNull(done.lastSync(), "now it has synced");
        assertNull(done.now());
        assertFalse(done.checking(), "its first round over");
        assertEquals(done, desk.cloud.status());
    }

    @Test
    void withoutAnAccountItIsOff() throws Exception {
        desk.connected = false;
        assertEquals(CloudSync.Status.OFF, desk.cloud.status());
        assertEquals(CloudSync.Status.OFF, desk.cloud.syncNow().get());
        desk.connected = true;
        assertChecking(desk.cloud.status(), "connected again: checked again");
    }

    private static void assertChecking(CloudSync.Status s, String when) {
        assertTrue(s.connected(), when + ": connected");
        assertNull(s.lastSync(), when + ": not synced yet");
        assertNull(s.error(), when);
        assertTrue(s.checking(), when + ": its first round, " + s);
    }
}

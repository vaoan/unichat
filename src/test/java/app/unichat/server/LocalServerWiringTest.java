package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import app.unichat.support.Storage;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How LocalServer joins the supervisor and the watchdog: tuwunel's grace and turn, and the watchdog's hands on the processes. */
final class LocalServerWiringTest {
    @TempDir Path dir;
    private final app.unichat.service.Changes changes = new app.unichat.service.Changes();
    private final List<String> ending = new CopyOnWriteArrayList<>();
    private final List<String> restarted = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicLong free = new java.util.concurrent.atomic.AtomicLong(50L << 30);
    private final Storage storage = new Storage(free::get, System::currentTimeMillis);
    private final Supervisor sup = new Supervisor(Duration.ZERO, Duration.ZERO, null, storage);

    LocalServerWiringTest() {
        sup.listen(new Supervisor.Listener() {
            @Override public void ending(String name) {
                ending.add(name);
                changes.changed();
            }
            @Override public void restarted(String name) {
                restarted.add(name);
                changes.changed();
            }
            @Override public void logged(String name) { changes.changed(); }
        });
    }

    @AfterEach
    void stop() {
        sup.stopAll();
    }

    @Test
    void tuwunelHasItsGraceAndStopsAfterTheBridges() {
        LocalServer.supervise(sup);
        assertEquals(LocalServer.HOMESERVER_GRACE, sup.graceOf(LocalServer.HOMESERVER));
        assertTrue(sup.stopsLast(LocalServer.HOMESERVER));
        assertEquals(Supervisor.GRACE, sup.graceOf("discord"));
    }

    /**
     * The disk nearly full: the watchdog stops the bridges, then tuwunel, through the supervisor (asked, not killed); with
     * room again tuwunel starts first, then the bridges.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "only to find a free port on 127.0.0.1 that nobody answers, inside the test")
    void theWatchdogPausesAndRestartsThroughTheSupervisorInTurn() throws Exception {
        LocalServer.supervise(sup);
        int nobody;
        try (ServerSocket gone = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            nobody = gone.getLocalPort();
        }
        String java = ProcessHandle.current().info().command().orElse("java");
        for (String name : List.of(LocalServer.HOMESERVER, "telegram")) {
            sup.start(name, dir, List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "polite"),
                    dir.resolve(name + ".log"));
        }
        for (String name : List.of(LocalServer.HOMESERVER, "telegram")) changes.until(() -> contains(dir.resolve(name + ".log"), "started"));
        Watchdog dog = LocalServer.watchdog(sup, Map.of(LocalServer.HOMESERVER, nobody, "telegram", nobody),
                () -> List.of("telegram", LocalServer.HOMESERVER), new BridgeStates(), () -> true, Set::of,
                new Watchdog.SessionKeeper() {
                    @Override public boolean fragile(String bridge) { return false; }
                    @Override public boolean safeToRestart(String bridge) { return true; }
                    @Override public void tick(boolean online, long now) { /* nothing here */ }
                }, storage);

        free.set(Storage.LOW_BYTES - 1);
        dog.check();
        assertEquals(List.of("telegram", LocalServer.HOMESERVER), ending, "the bridges first");
        assertTrue(contains(dir.resolve(LocalServer.HOMESERVER + ".log"), "goodbye"), "asked, and it ended by itself");

        free.set(Storage.ROOM_BYTES);
        dog.check();
        assertEquals(List.of(LocalServer.HOMESERVER, "telegram"), restarted, "the homeserver first");
    }

    /** A sign-in on a nearly full disk says why it can't, rather than start a server the watchdog would stop again. */
    @Test
    void aSignInOnANearlyFullDiskIsRefusedWithWhy() {
        assertDoesNotThrow(() -> LocalServer.refuseOnLowDisk(storage));
        free.set(Storage.LOW_BYTES - 1);
        storage.check();
        // A refusal: "Load older chats" and Telegram's keys show it as it is (OlderChatLoaderTest, NetworksPageTest).
        IOException refused = assertThrows(app.unichat.bridge.BridgeRefused.class, () -> LocalServer.refuseOnLowDisk(storage));
        assertEquals(Storage.signInRefusedText(storage.free()), refused.getMessage());
        assertTrue(String.valueOf(refused.getMessage()).contains("iniciar sesión"), "not that the server stopped: it may never have started");
    }

    private static boolean contains(Path f, String s) {
        try {
            return Files.exists(f) && Files.readString(f).contains(s);
        } catch (IOException e) {
            return false;
        }
    }

    /** The watchdog reads the computer's addresses as it's given them: a change of network is what it notices. */
    @Test
    void theWatchdogIsHandedTheComputersAddresses() {
        Set<String> wifi = Set.of("the Wi-Fi's");
        Watchdog dog = LocalServer.watchdog(sup, Map.of(), List::of, new BridgeStates(), () -> true, () -> wifi,
                new Watchdog.SessionKeeper() {
                    @Override public boolean fragile(String bridge) { return false; }
                    @Override public boolean safeToRestart(String bridge) { return true; }
                    @Override public void tick(boolean online, long now) { /* nothing here */ }
                }, storage);
        assertEquals(wifi, dog.addressesNow());
    }

    @Test
    void sharedSessionsReadEachBridgeInTheServersFolderWithTheStatesItsBridgesReport() throws Exception {
        BridgeDatabases dbs = new BridgeDatabases(dir);
        dbs.bridgev2("twitter");
        dbs.login("twitter", "1234", BridgeDatabases.TWITTER);
        BridgeStates states = new BridgeStates();
        BridgeSessions sessions = LocalServer.bridgeSessions(dir, states);
        java.time.Instant now = java.time.Instant.parse("2026-12-01T10:00:00Z");
        assertEquals(Map.of(), app.unichat.Present.of(sessions.read(now).get("twitter")).getFirst().fields(), "not reported working yet");

        BridgeDatabases.state(states, "twitter", "1234", "CONNECTED");
        assertEquals(Map.of("ct0", "csrf1", "auth_token", "auth1"),
                app.unichat.Present.of(sessions.read(now).get("twitter")).getFirst().fields());
    }
}

package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** No internet is nobody's fault: a bridge started then gave up for good (Discord), and each restart made the next wait longer. */
class WatchdogInternetTest {
    private static final long NOW = 100 * 60_000;

    private HttpServer everyoneAnswers;
    private boolean online = true;
    private final List<String> restarted = new ArrayList<>();
    private Watchdog dog;

    @BeforeEach
    void setUp() throws Exception {
        everyoneAnswers = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        everyoneAnswers.createContext("/", ex -> {
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        everyoneAnswers.start();
        int port = everyoneAnswers.getAddress().getPort();
        dog = new Watchdog(Map.of("tuwunel", port, "discord", port, "telegram", port), () -> List.of("tuwunel", "discord", "telegram"),
                new BridgeStates(), (name, why) -> restarted.add(name + ": " + why), () -> online);
    }

    @AfterEach
    void tearDown() {
        everyoneAnswers.stop(0);
    }

    @Test
    void withoutInternetOnlyAHungProcessIsRestarted() {
        assertNull(Watchdog.reason(new Watchdog.Health(0, NOW - 60 * 60_000, 0), NOW, false), "disconnected for an hour");
        assertNull(Watchdog.reason(new Watchdog.Health(0, -1, 9), NOW, false), "drops");
        assertEquals("not responding", Watchdog.reason(new Watchdog.Health(3, -1, 0), NOW, false));
        assertEquals("5 disconnections in 10 min", Watchdog.reason(new Watchdog.Health(0, -1, 5), NOW, true));
    }

    @Test
    void whenInternetReturnsEveryBridgeStartsAgainAtOnceButNotTheServer() {
        online = false; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        dog.check();
        assertEquals(List.of(), restarted);

        online = true;
        dog.check();
        assertEquals(List.of("discord: internet is back", "telegram: internet is back"), restarted);

        restarted.clear();
        dog.check();
        assertEquals(List.of(), restarted, "only once");
    }

    /** A keeper where facebook is fragile, and {@code safe} says whether it may be restarted. */
    private Watchdog withFragileFacebook(boolean[] safe) throws JsonProcessingException {
        int port = everyoneAnswers.getAddress().getPort();
        BridgeStates states = new BridgeStates();
        for (int i = 0; i < Watchdog.FLAPS; i++) {
            states.record("facebook", new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                    "{\"state_event\":\"" + "TRANSIENT_DISCONNECT" + "\",\"remote_id\":\"1\"}"), BridgeStates.now());
            states.record("facebook", new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                    "{\"state_event\":\"CONNECTED\",\"remote_id\":\"1\"}"), BridgeStates.now());
        }
        return new Watchdog(Map.of("facebook", port, "telegram", port), () -> List.of("facebook", "telegram"), states,
                (name, why) -> restarted.add(name + ": " + why), () -> online, new Watchdog.SessionKeeper() {
                    @Override public boolean fragile(String bridge) { return bridge.equals("facebook"); }
                    @Override public boolean safeToRestart(String bridge) { return !bridge.equals("facebook") || safe[0]; }
                    @Override public void tick(boolean on, long now) { /* the fake ignores it */ }
                });
    }

    @Test
    void returningInternetDoesNotRestartWhatCouldLoseItsSession() throws Exception {
        boolean[] safe = {false};
        Watchdog d = withFragileFacebook(safe);
        online = false; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        d.check();
        online = true;
        d.check();
        assertEquals(List.of("telegram: internet is back"), restarted, "and flapping doesn't either while it's not safe");
    }

    @Test
    void aFragileBridgeIsRestartedForItsOwnTroublesOnceItsSafe() throws Exception {
        boolean[] safe = {true};
        Watchdog d = withFragileFacebook(safe);
        d.check();
        assertEquals(List.of("facebook: 5 disconnections in 10 min"), restarted);
    }

    @Test
    void returningInternetDoesNotWaitForTheCooldown() {
        online = false; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        dog.check();
        online = true; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        dog.check();
        online = false; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        dog.check();
        restarted.clear();
        online = true;
        dog.check();
        assertEquals(List.of("discord: internet is back", "telegram: internet is back"), restarted);
    }

    private static final long T = 100 * 60_000;
    private final java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong(T);
    private final java.util.concurrent.atomic.AtomicReference<Set<String>> here = new java.util.concurrent.atomic.AtomicReference<>(Set.of("the hotspot's"));

    /** Discord's bridge reconnecting since a minute before {@link #T}, Telegram's fine, on this test's clock and addresses. */
    private Watchdog onTheHotspot() throws JsonProcessingException {
        int port = everyoneAnswers.getAddress().getPort();
        BridgeStates states = new BridgeStates();
        states.record("discord", new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"state_event\":\"TRANSIENT_DISCONNECT\",\"remote_id\":\"1\"}"), T - 60_000);
        states.record("telegram", new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"state_event\":\"CONNECTED\",\"remote_id\":\"1\"}"), T - 60_000);
        Watchdog d = new Watchdog(Map.of("tuwunel", port, "discord", port, "telegram", port), () -> List.of("tuwunel", "discord", "telegram"),
                states, (name, why) -> restarted.add(name + ": " + why), () -> online);
        d.addresses(here::get);
        d.clock(clock::get);
        d.check();
        return d;
    }

    private void checkAt(Watchdog d, long t) {
        clock.set(t);
        d.check();
    }

    /**
     * Going from the phone's hotspot to the Wi-Fi (2026-11-28) the internet never looked gone, yet Discord's bridge had
     * its connections on the old network ("connection reset", "failed to WebSocket dial") and its own reconnecting waits
     * up to 10 min. A bridge still reconnecting half a minute after the network changed starts over, once; one that
     * came back by itself, or the server, doesn't. One already reconnecting before the change still waits the half minute.
     */
    @Test
    void aBridgeStillReconnectingAfterTheNetworkChangedStartsOverOnce() throws Exception {
        Watchdog d = onTheHotspot();
        assertEquals(List.of(), restarted, "no change yet, and a minute reconnecting is no reason by itself");
        here.set(Set.of("the Wi-Fi's"));
        checkAt(d, T + 1_000);
        assertEquals(List.of(), restarted, "reconnecting since before the change, it still gets its half minute");
        checkAt(d, T + 1_000 + Watchdog.NETWORK_GRACE_MS);
        assertEquals(List.of("discord: the network changed"), restarted);
        restarted.clear();
        checkAt(d, T + 2_000 + Watchdog.NETWORK_GRACE_MS);
        assertEquals(List.of(), restarted, "only once for each change");
    }

    /** A Wi-Fi that keeps changing (back and forth every minute) restarts a bridge at most once in its gap. */
    @Test
    void aFlappingNetworkRestartsABridgeAtMostOnceInItsGap() throws Exception {
        Watchdog d = onTheHotspot();
        here.set(Set.of("the Wi-Fi's"));
        checkAt(d, T + 1_000);
        checkAt(d, T + 1_000 + Watchdog.NETWORK_GRACE_MS);
        assertEquals(1, restarted.size());
        here.set(Set.of("the hotspot's"));
        checkAt(d, T + 60_000);
        checkAt(d, T + 60_000 + Watchdog.NETWORK_GRACE_MS);
        assertEquals(1, restarted.size(), "the next change within the gap: no second restart");
        long later = T + 1_000 + Watchdog.NETWORK_GRACE_MS + Watchdog.NETWORK_MIN_GAP_MS;
        here.set(Set.of("the Wi-Fi's"));
        checkAt(d, later);
        checkAt(d, later + Watchdog.NETWORK_GRACE_MS);
        assertEquals(List.of("discord: the network changed", "discord: the network changed"), restarted, "past the gap, again");
    }

    /** No address for a moment (between two networks, or unreadable) is no change: back to the same, nothing restarts. */
    @Test
    void noAddressForAMomentIsNoChange() throws Exception {
        Watchdog d = onTheHotspot();
        here.set(Set.of());
        checkAt(d, T + 1_000);
        here.set(Set.of("the hotspot's"));
        checkAt(d, T + 2_000);
        checkAt(d, T + 2_000 + Watchdog.NETWORK_GRACE_MS);
        assertEquals(List.of(), restarted);
    }

    /** What a change of network is told by: this computer's own IPv4 addresses, never loopback's. */
    @Test
    void theAddressesAreTheComputersOwnWithoutLoopback() {
        Set<String> mine = Internet.addresses();
        org.junit.jupiter.api.Assertions.assertFalse(mine.contains(InetAddress.getLoopbackAddress().getHostAddress()), mine.toString());
        org.junit.jupiter.api.Assertions.assertTrue(mine.stream().noneMatch(a -> a.contains(":")), "IPv4 only: " + mine);
    }

    /** Only an address that says which network this is counts: IPv4, not loopback, not link-local (no DHCP answer yet). */
    @Test
    void onlyAnAddressThatSaysWhichNetworkCounts() throws Exception {
        org.junit.jupiter.api.Assertions.assertTrue(Internet.says(ip(192, 168, 2, 30)));
        org.junit.jupiter.api.Assertions.assertTrue(Internet.says(ip(172, 20, 10, 2)));
        org.junit.jupiter.api.Assertions.assertFalse(Internet.says(ip(169, 254, 12, 7)), "link-local");
        org.junit.jupiter.api.Assertions.assertFalse(Internet.says(ip(127, 0, 0, 1)), "loopback");
        byte[] v6 = new byte[16];
        v6[0] = (byte) 0xfe;
        v6[1] = (byte) 0x80;
        v6[15] = 1;
        org.junit.jupiter.api.Assertions.assertFalse(Internet.says(InetAddress.getByAddress(v6)), "IPv6");
    }

    private static InetAddress ip(int a, int b, int c, int d) throws java.net.UnknownHostException {
        return InetAddress.getByAddress(new byte[] {(byte) a, (byte) b, (byte) c, (byte) d});
    }
}

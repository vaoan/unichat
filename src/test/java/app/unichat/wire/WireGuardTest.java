package app.unichat.wire;

import app.unichat.api.Transcript;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only the token's holder on this computer calls the core: not another site through the browser, not another class through the JSON. */
class WireGuardTest {
    /** A role that takes one of a family. */
    @FunctionalInterface
    interface Ear {
        String hear(Transcript t);
    }

    private WireServer server;

    @BeforeEach
    void start() throws IOException {
        server = WireServer.start(Map.of("ear", new WireServer.Role(Ear.class, (Ear) t -> t.getClass().getSimpleName())));
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private String post(String host, String origin, String token, String body) throws IOException {
        return postAs(Contract.CURRENT.toString(), host, origin, token, body);
    }

    /** A call from a window built for {@code contract} ({@code ""}: one that says nothing). */
    private String postAs(String contract, String host, String origin, String token, String body) throws IOException {
        return postWith(contract, host, origin, token, "", body);
    }

    /** The same with {@code headers} (whole lines) besides. */
    private String postWith(String contract, String host, String origin, String token, String headers, String body) throws IOException {
        return postAt("/rpc", contract, host, origin, token, headers, body);
    }

    /** The same, to {@code path}. */
    private String postAt(String path, String contract, String host, String origin, String token, String headers, String body)
            throws IOException {
        int port = server.address().getPort();
        try (Socket s = plain(InetAddress.getLoopbackAddress(), port)) {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String head = "POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\n" + (origin.isEmpty() ? "" : "Origin: " + origin + "\r\n")
                    + (token.isEmpty() ? "" : "Authorization: Bearer " + token + "\r\n")
                    + (contract.isEmpty() ? "" : WireServer.CONTRACT + ": " + contract + "\r\n") + headers
                    + "Content-Type: application/json\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
            s.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().write(b);
            s.getOutputStream().flush();
            return new String(s.getInputStream().readAllBytes(), StandardCharsets.UTF_8); // closed with the socket
        }
    }

    private static final String CALL = "{\"role\":\"ear\",\"method\":\"hear\",\"args\":[{\"@type\":\"app.unichat.api.Transcript$Done\",\"text\":\"x\"}]}";

    private String here() {
        return "127.0.0.1:" + server.address().getPort();
    }

    /** A role that counts the calls that reach it. */
    @FunctionalInterface
    interface Counted {
        void hit();
    }

    private WireServer counting(java.util.concurrent.atomic.AtomicInteger hits) throws IOException {
        server.close();
        server = WireServer.start(Map.of("counted", new WireServer.Role(Counted.class, (Counted) hits::incrementAndGet)));
        return server;
    }

    private static final String HIT = "{\"role\":\"counted\",\"method\":\"hit\",\"args\":[]}";

    @Test
    void aWindowOfAnotherMajorIsRefusedFirst() throws IOException {
        java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
        counting(hits);
        String r = postAs("99.0", here(), "", server.token(), HIT);
        assertTrue(r.startsWith("HTTP/1.1 426"), r);
        assertTrue(r.contains("\"type\":\"contract\""), r);
        assertTrue(r.contains("This window was built for contract 99; the core speaks " + Contract.CURRENT.major()), r);
        assertEquals(0, hits.get(), "refused before the role is reached");
    }

    @Test
    void aWindowOfAnOlderMinorIsServed() throws IOException {
        java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
        counting(hits);
        String r = postAs(Contract.CURRENT.major() + ".0", here(), "", server.token(), HIT);
        assertTrue(r.startsWith("HTTP/1.1 200"), r);
        assertEquals(1, hits.get());
    }

    @Test
    void aWindowThatSaysNothingIsRefused() throws IOException {
        java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
        counting(hits);
        assertTrue(postAs("", here(), "", server.token(), HIT).startsWith("HTTP/1.1 426"));
        assertTrue(postAs("one.two", here(), "", server.token(), HIT).startsWith("HTTP/1.1 426"), "nor one that says it badly");
        assertEquals(0, hits.get());
    }

    private String get(String path, String token) throws IOException {
        int port = server.address().getPort();
        try (Socket s = plain(InetAddress.getLoopbackAddress(), port)) {
            s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: " + here() + "\r\n"
                    + (token.isEmpty() ? "" : "Authorization: Bearer " + token + "\r\n") + "Connection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
            return new String(s.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void theRolesAreReadableWithTheToken() throws IOException {
        String r = get("/roles", server.token());
        assertTrue(r.startsWith("HTTP/1.1 200"), r);
        assertTrue(r.contains("\"version\" : \"" + Contract.CURRENT + "\"") || r.contains("\"version\":\"" + Contract.CURRENT + "\""), r);
        assertTrue(r.contains("\"hear\""), "the served role's methods: " + r);
        assertTrue(get("/roles", "").startsWith("HTTP/1.1 401"));
        assertTrue(get("/roles", "0".repeat(64)).startsWith("HTTP/1.1 401"));
    }

    @Test
    void theWindowSaysWhatItCanPlayAndTheCoreKeepsIt() throws IOException {
        int port = server.address().getPort();
        byte[] b = CALL.getBytes(StandardCharsets.UTF_8);
        try (Socket s = plain(InetAddress.getLoopbackAddress(), port)) {
            s.getOutputStream().write(("POST /rpc HTTP/1.1\r\nHost: " + here() + "\r\nAuthorization: Bearer " + server.token()
                    + "\r\n" + WireServer.CONTRACT + ": " + Contract.CURRENT + "\r\n" + WireServer.WINDOW + ": w7\r\n"
                    + WireServer.PLAYS + ": webm, ogg,webp-animated,,lottie\r\nContent-Type: application/json\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().write(b);
            s.getOutputStream().flush();
            assertTrue(new String(s.getInputStream().readAllBytes(), StandardCharsets.UTF_8).startsWith("HTTP/1.1 200"));
        }
        assertEquals(java.util.Set.of("webm", "ogg", "webp-animated", "lottie"), server.plays("w7"));
        assertEquals(java.util.Set.of(), server.plays("another"), "a window that said nothing plays nothing special");
    }

    @Test
    void theTokensHolderIsAnswered() throws IOException {
        String r = post(here(), "", server.token(), CALL);
        assertTrue(r.startsWith("HTTP/1.1 200"), r);
        assertTrue(r.contains("\"value\":\"Done\""), r);
    }

    @Test
    void noTokenOrAnotherIsRefused() throws IOException {
        assertTrue(post(here(), "", "", CALL).startsWith("HTTP/1.1 401"));
        assertTrue(post(here(), "", "0".repeat(64), CALL).startsWith("HTTP/1.1 401"));
    }

    @Test
    void anotherSiteThroughTheBrowserIsRefusedEvenWithTheToken() throws IOException {
        assertTrue(post("evil.example:" + server.address().getPort(), "", server.token(), CALL).startsWith("HTTP/1.1 403"), "DNS rebinding");
        assertTrue(post(here(), "http://evil.example", server.token(), CALL).startsWith("HTTP/1.1 403"), "another site's page");
    }

    @Test
    void theJsonNeverNamesAClassOutsideTheApp() throws IOException {
        String gadget = CALL.replace("app.unichat.api.Transcript$Done", "java.util.concurrent.atomic.AtomicReference");
        String r = post(here(), "", server.token(), gadget);
        assertTrue(r.contains("\"ok\":false"), r);
    }

    @Test
    void itListensOnThisComputerOnly() throws IOException {
        assertEquals("127.0.0.1", server.address().getHost()); // NOPMD: AvoidUsingHardCodedIP, the loopback address is what is checked
        InetAddress outside = java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i -> java.util.Collections.list(i.getInetAddresses()).stream())
                .filter(a -> !a.isLoopbackAddress() && a instanceof java.net.Inet4Address).findFirst().orElse(null);
        if (outside == null) return; // no other address here to try
        assertThrows(IOException.class, () -> {
            try (Socket s = plain(outside, server.address().getPort())) {
                s.getOutputStream().write(0);
            }
        });
    }

    /** A role that tells its listeners at once, as the sync thread does. */
    interface Loud {
        void add(Hearing h);

        void shout(String what);

        Hearing hearing();
    }

    /** A role that keeps its listeners in a list, as Forwarding, PinnedMessages, UploadQueue and the keys do. */
    interface Ears {
        void addEar(Hearing h);

        void removeEar(Hearing h);
    }

    /** A role with two lists. */
    interface TwoEars {
        void addEar(Hearing h);

        void removeEar(Hearing h);

        void addOther(Hearing h);

        void removeOther(Hearing h);
    }

    /** A role that hands out another. */
    @FunctionalInterface
    interface Parent {
        Ears ears();
    }

    /** A role whose answer never comes. */
    @FunctionalInterface
    interface Slow {
        java.util.concurrent.CompletableFuture<String> never();
    }

    @FunctionalInterface
    interface Hearing {
        void heard(String what); // lgtm[java/unused-parameter] what crosses the wire is the test: its size, never its use
    }

    /** An app class that is a callback: what a call could ask the JSON to build in place of one. */
    static final class Recorder implements Hearing {
        @Override public void heard(String what) { /* nothing: being built is the harm */ }
    }

    private static WireServer loud(java.util.List<Hearing> told, WireServer.Limits limits) throws IOException {
        Loud role = new Loud() {
            @Override public void add(Hearing h) { told.add(h); }
            @Override public void shout(String what) { for (Hearing h : told) h.heard(what); }
            @Override public Hearing hearing() { // a new one each time: the same one is one handle
                return new Hearing() {
                    @Override public void heard(String what) { /* nobody */ }
                };
            }
        };
        return WireServer.start(Map.of("loud", new WireServer.Role(Loud.class, role)), 0, limits);
    }

    private static String post(WireServer s, String body) throws IOException {
        int port = s.address().getPort();
        try (Socket sock = plain(InetAddress.getLoopbackAddress(), port)) {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String head = "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nAuthorization: Bearer " + s.token()
                    + "\r\n" + WireServer.CONTRACT + ": " + Contract.CURRENT + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
            sock.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            sock.getOutputStream().write(b);
            return new String(sock.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void aCallbackIsOnlyEverACallbackNeverAnObjectTheJsonMakes() throws IOException {
        java.util.List<Hearing> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (WireServer s = loud(told, WireServer.Limits.DEFAULT)) {
            String r = post(s, "{\"role\":\"loud\",\"method\":\"add\",\"args\":[{\"@type\":\"app.unichat.wire.WireGuardTest$Recorder\"}]}");
            assertTrue(r.contains("\"ok\":false"), r);
            assertTrue(told.isEmpty());
        }
    }

    @Test
    void aWindowThatStopsReadingNeverHoldsTheCoreUp() throws Exception {
        java.util.List<Hearing> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (WireServer s = loud(told, new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMinutes(1)));
             Socket stuck = plain(InetAddress.getLoopbackAddress(), s.address().getPort())) {
            stuck.getOutputStream().write(("GET /events HTTP/1.1\r\nHost: 127.0.0.1:" + s.address().getPort() + "\r\nAuthorization: Bearer "
                    + s.token() + "\r\n" + WireServer.CONTRACT + ": " + Contract.CURRENT + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            stuck.getOutputStream().flush();
            assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"add\",\"args\":[{\"callback\":\"c1\"}]}").contains("\"ok\":true"));
            String big = "x".repeat(64 * 1024);
            for (int i = 0; i < 400; i++) told.getFirst().heard(big); // 25 MB to a socket never read: each returns at once
            assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"shout\",\"args\":[\"still here\"]}").contains("\"ok\":true"));
        }
    }

    @Test
    void whatItKeepsForAWindowHasALimit() throws IOException {
        java.util.List<Hearing> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (WireServer s = loud(told, new WireServer.Limits(1 << 20, 3, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMinutes(1)))) {
            for (int i = 0; i < 3; i++) {
                assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"add\",\"args\":[{\"callback\":\"c" + i + "\"}]}").contains("\"ok\":true"));
            }
            assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"add\",\"args\":[{\"callback\":\"c9\"}]}").contains("\"ok\":false"), "callbacks");
            assertEquals(3, told.size());
        }
        try (WireServer s = loud(told, new WireServer.Limits(1 << 20, 3, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMinutes(1)))) {
            for (int i = 0; i < 3; i++) assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"hearing\",\"args\":[]}").contains("\"ref\""));
            assertTrue(post(s, "{\"role\":\"loud\",\"method\":\"hearing\",\"args\":[]}").contains("\"ok\":false"), "roles handed out");
        }
    }

    @Test
    void aCallTooBigIsRefusedUnread() throws IOException {
        try (WireServer s = loud(new java.util.ArrayList<>(), new WireServer.Limits(1024, 1000, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMinutes(1)))) {
            String r = post(s, "{\"role\":\"loud\",\"method\":\"shout\",\"args\":[\"" + "x".repeat(4096) + "\"]}");
            assertTrue(r.startsWith("HTTP/1.1 413"), r);
        }
    }

    /** A job waited for too long is given up on, not stopped: a sign-in waiting on the person goes on in the core. */
    @Test
    void aJobGivenUpOnGoesOn() throws IOException {
        java.util.concurrent.CompletableFuture<String> job = new java.util.concurrent.CompletableFuture<>();
        Slow slow = () -> job;
        try (WireServer s = WireServer.start(Map.of("slow", new WireServer.Role(Slow.class, slow)), 0,
                new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMillis(200), 10, java.time.Duration.ofMinutes(1)))) {
            assertTrue(post(s, "{\"role\":\"slow\",\"method\":\"never\",\"args\":[]}").contains("TimeoutException"));
            assertFalse(job.isDone(), "the job itself goes on");
        }
    }

    /** A sign-in with a code from the phone, a big download: the window waits for them as long as a person might. */
    @Test
    void aWindowWaitsForAJobAsLongAsAPersonMight() {
        assertTrue(WireServer.Limits.DEFAULT.patience().compareTo(java.time.Duration.ofMinutes(30)) >= 0);
    }

    @Test
    void aFutureThatNeverEndsIsGivenUpOn() throws IOException {
        Slow slow = java.util.concurrent.CompletableFuture::new;
        try (WireServer s = WireServer.start(Map.of("slow", new WireServer.Role(Slow.class, slow)), 0,
                new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMillis(200), 10, java.time.Duration.ofMinutes(1)))) {
            String r = post(s, "{\"role\":\"slow\",\"method\":\"never\",\"args\":[]}");
            assertTrue(r.contains("TimeoutException"), r);
        }
    }

    /** A page's session never speaks as a window on this disk (the Java window: its steps, a recovery code shown in it). */
    @Test
    void aPageNeverSpeaksAsAWindowOnThisDisk() throws Exception {
        String page = session(server.oneTimeCode(java.time.Duration.ofMinutes(1)));
        String origin = "http://" + here();
        String java = WireServer.WINDOW + ": java\r\n";
        String c = Contract.CURRENT.toString();
        assertTrue(postWith(c, here(), origin, page, java, CALL).startsWith("HTTP/1.1 200"), "nobody holds it yet");
        assertFalse(server.onThisDisk("java"));
        assertTrue(postWith(c, here(), "", server.token(), java + WireServer.FILES + ": paths\r\n", CALL).startsWith("HTTP/1.1 200"));
        assertTrue(server.onThisDisk("java"), "it names files by their paths, with the owner's token");
        assertTrue(postWith(c, here(), origin, page, java, CALL).startsWith("HTTP/1.1 403"), "a page naming it is refused");
        assertTrue(postWith(c, here(), origin, page, WireServer.WINDOW + ": tab-1\r\n", CALL).startsWith("HTTP/1.1 200"), "its own it may");
        assertFalse(server.onThisDisk("tab-1"));
    }

    /** The window of the core's own program (it never calls here) is reserved: no page speaks as it. */
    @Test
    void aWindowInTheCoresProgramIsReserved() throws Exception {
        server.reserve("java");
        String page = session(server.oneTimeCode(java.time.Duration.ofMinutes(1)));
        assertTrue(postWith(Contract.CURRENT.toString(), here(), "http://" + here(), page, WireServer.WINDOW + ": java\r\n", CALL)
                .startsWith("HTTP/1.1 403"));
        assertTrue(server.onThisDisk("java"));
    }

    /** Nor does a page name a window on this disk to fetch a file or to upload one. */
    @Test
    void aPageFetchesAndUploadsOnlyAsItsOwnWindows() throws Exception {
        server.reserve("java");
        String page = session(server.oneTimeCode(java.time.Duration.ofMinutes(1)));
        String c = Contract.CURRENT.toString();
        String origin = "http://" + here();
        assertTrue(postAt("/upload", c, here(), origin, page, WireServer.WINDOW + ": java\r\n", "x").startsWith("HTTP/1.1 403"));
        String own = postAt("/upload", c, here(), origin, page, WireServer.WINDOW + ": tab-1\r\n", "x");
        assertTrue(own.startsWith("HTTP/1.1 200"), "its own it may: " + own);
        assertTrue(get("/file/none?window=java", page).startsWith("HTTP/1.1 403"));
        String mine = get("/file/none?window=tab-1", page);
        assertTrue(mine.startsWith("HTTP/1.1 404"), "its own: only not there: " + mine);
    }

    @Test
    void theCodeInTheAddressOpensOneSessionOnceAndSoon() throws Exception {
        String code = server.oneTimeCode(java.time.Duration.ofMinutes(1));
        String page = session(code);
        assertFalse(page.isEmpty(), "the page gets a session for its code");
        assertNotEquals(server.token(), page, "its own, never the owner's (FileHandlesTest.aPagesSessionNeverGetsPathsByAskingForThem)");
        assertTrue(session(code).isEmpty(), "never twice");
        String late = server.oneTimeCode(java.time.Duration.ZERO);
        assertTrue(session(late).isEmpty(), "never late");
        assertTrue(session("0".repeat(64)).isEmpty(), "never one it didn't give");
    }

    /** A tab reloaded has lost its token (kept only in memory): the code each trade gives back opens the next session, once. */
    @Test
    void eachSessionGivesTheCodeForTheNextOnce() throws Exception {
        String first = server.oneTimeCode(java.time.Duration.ofMinutes(1));
        String again = answer(first, "again");
        assertFalse(again.isEmpty(), "a code for a reload");
        assertFalse(answer(again, "token").isEmpty(), "it opens a session");
        assertTrue(answer(again, "token").isEmpty(), "once");
    }

    private String session(String code) throws IOException {
        return answer(code, "token");
    }

    private String answer(String code, String field) throws IOException {
        String r;
        int port = server.address().getPort();
        try (Socket sock = plain(InetAddress.getLoopbackAddress(), port)) {
            byte[] b = ("{\"code\":\"" + code + "\"}").getBytes(StandardCharsets.UTF_8);
            String head = "POST /session HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nOrigin: http://127.0.0.1:" + port
                    + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n";
            sock.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            sock.getOutputStream().write(b);
            r = new String(sock.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
        String key = "\"" + field + "\":\"";
        int at = r.indexOf(key);
        return at < 0 ? "" : r.substring(at + key.length(), r.indexOf('"', at + key.length()));
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SOCKET", justification = "plain HTTP to the test's own server, as a browser on this computer speaks to it")
    private static Socket plain(InetAddress at, int port) throws IOException {
        return new Socket(at, port);
    }

    /**
     * A page that sends the same callback again gets the same one back: added again, a role keeping a list would keep
     * it again, and again, without limit. A listener the window already gave is never given twice, for every role.
     */
    @Test
    void aListenerGivenAgainIsGivenOnceWhateverTheRole() throws IOException {
        java.util.List<Hearing> ears = new java.util.concurrent.CopyOnWriteArrayList<>();
        Ears role = new Ears() {
            @Override public void addEar(Hearing h) { ears.add(h); }
            @Override public void removeEar(Hearing h) { ears.remove(h); }
        };
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, role)), 0, WireServer.Limits.DEFAULT)) {
            for (int i = 0; i < 100; i++) {
                assertTrue(post(s, "{\"role\":\"ears\",\"method\":\"addEar\",\"args\":[{\"callback\":\"c1\"}]}").contains("\"ok\":true"));
            }
            assertEquals(1, ears.size(), "the same one, once");
            assertTrue(post(s, "{\"role\":\"ears\",\"method\":\"removeEar\",\"args\":[{\"callback\":\"c1\"}]}").contains("\"ok\":true"));
            assertEquals(0, ears.size(), "taken away once, it's gone");
            assertTrue(post(s, "{\"role\":\"ears\",\"method\":\"addEar\",\"args\":[{\"callback\":\"c1\"}]}").contains("\"ok\":true"));
            assertEquals(1, ears.size(), "and given again after, it's heard again");
        }
    }

    /** An Ears role keeping what it hears in {@code ears}. */
    private static Ears ears(java.util.List<Hearing> ears) {
        return new Ears() {
            @Override public void addEar(Hearing h) { ears.add(h); }
            @Override public void removeEar(Hearing h) { ears.remove(h); }
        };
    }

    private static String ear(String role, String method) {
        return "{\"role\":\"" + role + "\",\"method\":\"" + method + "\",\"args\":[{\"callback\":\"c1\"}]}";
    }

    /**
     * Another role's "remove…" of the same id took the window's registration away, so the next "add…" was given a new
     * callback and the first role kept both: only a registration's own "remove…" takes it back.
     */
    @Test
    void anotherRolesRemoveDoesntLetTheSameIdBeAddedAgain() throws IOException {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<Hearing> theirs = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, ears(mine)),
                "other", new WireServer.Role(Ears.class, ears(theirs))), 0, WireServer.Limits.DEFAULT)) {
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            assertTrue(post(s, ear("other", "removeEar")).contains("\"ok\":true"));
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            assertEquals(1, mine.size(), "still the one: " + mine);
            assertTrue(post(s, ear("other", "addEar")).contains("\"ok\":true"));
            assertEquals(1, theirs.size(), "the other role is given its own");
            s.withdraw("other");
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            assertEquals(1, mine.size(), "withdrawing the other took nothing of this one's");
            assertEquals(1, s.callbacksOf("ears"));
        }
    }

    /** An Ears role whose "add…" waits at {@code open} once it has {@code begun}: a call still on its way. */
    private static Ears held(java.util.List<Hearing> ears, java.util.concurrent.CountDownLatch begun, java.util.concurrent.CountDownLatch open) {
        return new Ears() {
            @Override public void addEar(Hearing h) {
                begun.countDown();
                try {
                    open.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                ears.add(h);
            }
            @Override public void removeEar(Hearing h) { ears.remove(h); }
        };
    }

    /** Two adds of the same id at once both passed the check before either was kept: claiming it is one step. */
    @Test
    void theSameListenerAddedAtOnceIsGivenOnce() throws Exception {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        var begun = new java.util.concurrent.CountDownLatch(1);
        var open = new java.util.concurrent.CountDownLatch(1);
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, held(mine, begun, open))), 0, WireServer.Limits.DEFAULT)) {
            var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> postQuietly(s, ear("ears", "addEar")));
            begun.await(); // the first is at the role, not kept yet
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"), "the second answers: given already");
            open.countDown();
            assertTrue(first.get().contains("\"ok\":true"));
            assertEquals(1, mine.size(), "given once: " + mine.size());
        }
    }

    /**
     * A remove while its add was still on its way found nothing at the role, then took the add's claim and callback
     * away: the role kept a callback nothing counted nor undid. The add, back, finds it taken back and undoes it.
     */
    @Test
    void aRemoveWhileItsAddIsOnItsWayLeavesNothingHeld() throws Exception {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        var begun = new java.util.concurrent.CountDownLatch(1);
        var open = new java.util.concurrent.CountDownLatch(1);
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, held(mine, begun, open))), 0, WireServer.Limits.DEFAULT)) {
            var adding = java.util.concurrent.CompletableFuture.supplyAsync(() -> postQuietly(s, ear("ears", "addEar")));
            begun.await();
            assertTrue(post(s, ear("ears", "removeEar")).contains("\"ok\":true"));
            open.countDown();
            assertTrue(adding.get().contains("\"ok\":true"));
            assertEquals(java.util.List.of(), mine, "the role holds nothing");
            assertEquals(0, s.callbacksHeld(), "nor the wire");
        }
    }

    /** A remove of an id never added makes a callback for it: let go at once, it isn't kept. */
    @Test
    void aRemoveOfWhatWasNeverAddedKeepsNothing() throws IOException {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, ears(mine))), 0, WireServer.Limits.DEFAULT)) {
            for (int i = 0; i < 5; i++) assertTrue(post(s, ear("ears", "removeEar").replace("c1", "c" + i)).contains("\"ok\":true"));
            assertEquals(0, s.callbacksHeld());
        }
    }

    /** One callback given to many "add…"s of one role counted once against the limit: the limit counts registrations. */
    @Test
    void theLimitCountsRegistrationsNotJustCallbacks() throws IOException {
        java.util.List<Hearing> heard = new java.util.concurrent.CopyOnWriteArrayList<>();
        TwoEars role = new TwoEars() {
            @Override public void addEar(Hearing h) { heard.add(h); }
            @Override public void removeEar(Hearing h) { heard.remove(h); }
            @Override public void addOther(Hearing h) { heard.add(h); }
            @Override public void removeOther(Hearing h) { heard.remove(h); }
        };
        WireServer.Limits two = new WireServer.Limits(1 << 20, 2, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMinutes(1));
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(TwoEars.class, role)), 0, two)) {
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            assertTrue(post(s, ear("ears", "addOther")).contains("\"ok\":true"), "one callback, two registrations");
            assertTrue(post(s, ear("ears", "addEar").replace("c1", "c2")).contains("Too many callbacks"));
            assertEquals(2, heard.size());
        }
    }

    /** A role handed out takes its callbacks as its served role's: withdrawn, that one takes them along. */
    @Test
    void aServedRoleWithdrawnTakesItsHandedOutRolesCallbacks() throws IOException {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        Ears handed = ears(mine);
        Parent parent = () -> handed;
        try (WireServer s = WireServer.start(Map.of("parent", new WireServer.Role(Parent.class, parent)), 0, WireServer.Limits.DEFAULT)) {
            String answer = post(s, "{\"role\":\"parent\",\"method\":\"ears\",\"args\":[]}");
            java.util.regex.Matcher ref = java.util.regex.Pattern.compile("\"ref\":\"([^\"]+)\"").matcher(answer);
            assertTrue(ref.find(), answer);
            assertTrue(post(s, ear(ref.group(1), "addEar")).contains("\"ok\":true"));
            assertEquals(1, s.callbacksOf("parent"));
            s.withdraw("parent");
            assertEquals(0, s.callbacksHeld(), "they went with it");
        }
    }

    private static String postQuietly(WireServer s, String body) {
        try {
            return post(s, body);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** An "add…" the role refused isn't held: given again, it's given. */
    @Test
    void anAddTheRoleRefusedIsntHeld() throws IOException {
        java.util.List<Hearing> mine = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicBoolean refuse = new java.util.concurrent.atomic.AtomicBoolean(true);
        Ears role = new Ears() {
            @Override public void addEar(Hearing h) {
                if (refuse.get()) throw new IllegalStateException("not now");
                mine.add(h);
            }
            @Override public void removeEar(Hearing h) { mine.remove(h); }
        };
        try (WireServer s = WireServer.start(Map.of("ears", new WireServer.Role(Ears.class, role)), 0, WireServer.Limits.DEFAULT)) {
            assertFalse(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            refuse.set(false);
            assertTrue(post(s, ear("ears", "addEar")).contains("\"ok\":true"));
            assertEquals(1, mine.size());
        }
    }
}

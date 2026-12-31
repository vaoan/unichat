package app.unichat.wire;

import app.unichat.api.Reads;
import app.unichat.support.Drawing;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.UndeclaredThrowableException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A window's calls to the core have deadlines, and a call the core can't answer never holds the window long: three
 * freezes on Windows (2026-12-30) were each one call waiting out the link's minute, as long as the window's watch
 * waits before starting again. Reads wait briefly and are asked again on a dead connection; writes wait longer and are
 * never asked twice; what's given up on is said, and the core says its slow calls.
 */
class WireDeadlineTest {
    /** A role with a read and a write, and a job. */
    interface Asks {
        @Reads
        String look();

        String write(String value);

        CompletableFuture<String> job();
    }

    /** A role whose read waits for {@code answer} (the core stuck), its write and job answered at once. */
    private static Asks stuckUntil(CountDownLatch answer) {
        return new Asks() {
            @Override public String look() {
                try {
                    answer.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "seen";
            }

            @Override public String write(String value) { return value; }

            @Override public CompletableFuture<String> job() { return CompletableFuture.completedFuture("done"); }
        };
    }

    private static WireServer serving(Asks asks) throws IOException {
        return WireServer.start(Map.of("asks", new WireServer.Role(Asks.class, asks)));
    }

    /** Every setting the preferences give is a read: one not marked waited a write's 20 s on the UI thread, never asked again. */
    @Test
    void everyGetterOfThePreferencesIsARead() {
        List<String> unmarked = java.util.Arrays.stream(app.unichat.api.Preferences.class.getMethods())
                .filter(m -> m.getParameterCount() == 0 && m.getReturnType() != void.class && !java.lang.reflect.Modifier.isStatic(m.getModifiers()))
                .filter(m -> !WireMethods.reads(m)).map(java.lang.reflect.Method::getName).sorted().toList();
        assertEquals(List.of(), unmarked);
    }

    /** A window in another language tells reads from writes by the contract: each read's form says so, a write's doesn't. */
    @Test
    void theContractSaysWhichCallsAreReads() {
        var asks = Contract.of(Map.of("asks", new WireServer.Role(Asks.class, stuckUntil(new CountDownLatch(0))))).path("roles").path("asks");
        assertTrue(asks.path("look").get(0).path("reads").asBoolean(), "a read: " + asks.path("look"));
        assertTrue(asks.path("write").get(0).path("reads").isMissingNode(), "a write: " + asks.path("write"));
    }

    @Test
    void aCallMadeWhileDrawingIsKeptForTheTestsToFail() throws IOException {
        CountDownLatch now = new CountDownLatch(0);
        try (WireServer core = serving(stuckUntil(now)); WireClient link = WireClient.connect(core.address(), core.token())) {
            Asks asks = link.role("asks", Asks.class);
            Drawing.takeCalls();
            asks.look();
            assertEquals(List.of(), Drawing.takeCalls(), "a call made elsewhere is no drawing's");
            Drawing.run(asks::look);
            List<String> kept = Drawing.takeCalls();
            assertEquals(1, kept.size(), "kept: " + kept);
            assertTrue(kept.getFirst().startsWith("asks.look"), "named role.method: " + kept);
        }
    }

    /** A link made as impatient as can be: the core, stuck, never answers in time. */
    private static final Duration NO_TIME = Duration.ofNanos(1);

    @Test
    void aStuckReadIsGivenUpOnAfterItsDeadlineAndSaid() throws IOException {
        CountDownLatch answer = new CountDownLatch(1);
        List<String> said = new CopyOnWriteArrayList<>();
        try (WireServer core = serving(stuckUntil(answer)); WireClient link = WireClient.connect(core.address(), core.token(), NO_TIME)) {
            try {
                link.logTo(said::add);
                Asks asks = link.role("asks", Asks.class);
                UndeclaredThrowableException late = assertThrows(UndeclaredThrowableException.class, asks::look);
                assertInstanceOf(java.net.http.HttpTimeoutException.class, late.getCause());
                assertEquals(1, said.size(), "said once: " + said);
                assertTrue(said.getFirst().matches("Wire: asks\\.look had no answer from the core in \\d+ ms; given up"), said.getFirst());
            } finally {
                answer.countDown(); // before the core closes: it waits for its calls
            }
        }
    }

    /**
     * Once a call of the UI thread wasn't answered, the UI thread asks nothing more until the core answers something:
     * a redraw asking several things one after another waited each one's deadline out, more than the watch's minute in all.
     */
    @Test
    void theUiThreadAsksNothingMoreOfACoreThatDidntAnswerItUntilItAnswersAgain() throws Exception {
        CountDownLatch answer = new CountDownLatch(1);
        List<String> said = new CopyOnWriteArrayList<>();
        try (WireServer core = serving(stuckUntil(answer)); WireClient link = WireClient.connect(core.address(), core.token(), NO_TIME)) {
            try {
                link.logTo(said::add);
                Asks asks = link.role("asks", Asks.class);
                List<Throwable> failed = new CopyOnWriteArrayList<>();
                Runnable onUi = () -> {
                    try {
                        asks.look();
                    } catch (UndeclaredThrowableException e) {
                        failed.add(e.getCause());
                    }
                };
                onTheUiThread(onUi);
                onTheUiThread(onUi);
                assertEquals(2, failed.size());
                assertTrue(failed.stream().allMatch(java.net.http.HttpTimeoutException.class::isInstance), "both given up on: " + failed);
                assertTrue(said.get(0).startsWith("Wire: asks.look had no answer from the core in "), said.toString());
                assertTrue(said.get(1).matches("Wire: asks\\.look not asked from the UI thread: the core hasn't answered it for \\d+ ms"),
                        said.toString());
                assertEquals("done", asks.job().get(), "the core answers, elsewhere");
                onTheUiThread(onUi);
                assertTrue(said.get(2).startsWith("Wire: asks.look had no answer from the core in "), "asked again: " + said);
            } finally {
                answer.countDown();
            }
        }
    }

    /** {@code r} run on a thread named as JavaFX's UI thread, waited for. */
    private static void onTheUiThread(Runnable r) throws InterruptedException {
        Thread ui = new Thread(r, "JavaFX Application Thread");
        ui.start();
        ui.join(); // lesson-ok: test-future-join, a Thread's
    }

    @Test
    void onTheUiThreadReadsWaitBrieflyAndWritesLongerWithinTheWatch() throws Exception {
        try (WireServer core = serving(stuckUntil(new CountDownLatch(0))); WireClient link = WireClient.connect(core.address(), core.token())) {
            java.lang.reflect.Method look = Asks.class.getMethod("look");
            java.lang.reflect.Method write = Asks.class.getMethod("write", String.class);
            assertEquals(WireClient.PATIENCE, link.deadline(look), "a read off the UI thread: a long list, where nothing waits on it");
            assertEquals(WireClient.PATIENCE, link.deadline(write), "a write off the UI thread");
            AtomicReference<Duration> onUi = new AtomicReference<>();
            AtomicReference<Duration> readOnUi = new AtomicReference<>();
            onTheUiThread(() -> {
                onUi.set(link.deadline(write));
                readOnUi.set(link.deadline(look));
            });
            assertEquals(WireClient.UI_WRITE_PATIENCE, onUi.get(), "a write on the UI thread (a click)");
            assertEquals(WireClient.READ_PATIENCE, readOnUi.get(), "a read there too");
            assertTrue(WireClient.READ_PATIENCE.compareTo(WireClient.UI_WRITE_PATIENCE) < 0, "reads are the shorter");
        }
    }

    @Test
    void aDeadConnectionIsAskedOnceMoreForAReadNeverForAWrite() throws Exception {
        try (DeadFirst core = new DeadFirst()) {
            List<String> said = new CopyOnWriteArrayList<>();
            try (WireClient link = WireClient.connect(core.address(), "t")) {
                link.logTo(said::add);
                assertEquals("fine", link.role("asks", Asks.class).look(), "the read asked again on a live one");
                assertEquals(2, core.calls.get(), "asked twice");
                assertTrue(said.stream().anyMatch(l -> l.startsWith("Wire: asks.look lost its connection after ") && l.endsWith("asked once more")),
                        "said: " + said);
            }
        }
        try (DeadFirst core = new DeadFirst(); WireClient link = WireClient.connect(core.address(), "t")) {
            Asks asks = link.role("asks", Asks.class);
            UndeclaredThrowableException dead = assertThrows(UndeclaredThrowableException.class, () -> {
                var _ = asks.write("x");
            });
            assertInstanceOf(IOException.class, dead.getCause());
            assertEquals(1, core.calls.get(), "a write the core may have done is never asked twice");
        }
    }

    @Test
    void theCoreSaysEachCallSlowerThanItsThresholdButNotAJob() throws Exception {
        List<String> said = new CopyOnWriteArrayList<>();
        try (WireServer core = serving(stuckUntil(new CountDownLatch(0))); WireClient link = WireClient.connect(core.address(), core.token(), "slowpoke")) {
            Asks asks = link.role("asks", Asks.class);
            core.sayCallsSlowerThan(Duration.ofHours(1), said::add);
            asks.look();
            assertEquals(List.of(), said, "a quick call is said nowhere");
            core.sayCallsSlowerThan(Duration.ZERO, said::add); // every call is slow now
            asks.look();
            assertEquals(1, said.size(), "said: " + said);
            assertTrue(said.getFirst().matches("Wire: asks\\.look for window slowpoke took \\d+ ms \\(\\d+ ms waiting for a turn to answer\\)"),
                    said.getFirst());
            assertEquals("done", asks.job().get());
            assertEquals(1, said.size(), "a job takes what it takes: " + said);
        }
    }

    /**
     * A core whose first call's connection dies unanswered (it closes, as one the core dropped while idle: "header parser
     * received no bytes"), and which answers the rest: its events are only "ready".
     */
    private static final class DeadFirst implements AutoCloseable {
        final AtomicInteger calls = new AtomicInteger();
        private final ServerSocket socket;
        private final List<Socket> open = new CopyOnWriteArrayList<>();

        @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake core on 127.0.0.1, plain HTTP as the link speaks")
        DeadFirst() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread accept = new Thread(() -> {
                while (!socket.isClosed()) {
                    try {
                        Socket s = socket.accept();
                        open.add(s);
                        Thread.ofVirtual().start(() -> serve(s));
                    } catch (IOException closed) {
                        return;
                    }
                }
            }, "dead-first");
            accept.setDaemon(true);
            accept.start();
        }

        URI address() { return URI.create("http://127.0.0.1:" + socket.getLocalPort() + "/"); }

        private void serve(Socket s) {
            try (s; InputStream in = s.getInputStream(); OutputStream out = s.getOutputStream()) {
                while (true) {
                    String head = head(in);
                    if (head == null) return;
                    if (head.startsWith("GET /events")) {
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nTransfer-Encoding: chunked\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        byte[] ready = ": ready\n\n".getBytes(StandardCharsets.US_ASCII);
                        out.write((Integer.toHexString(ready.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
                        out.write(ready);
                        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        in.transferTo(OutputStream.nullOutputStream()); // held open until the window goes
                        return;
                    }
                    int length = 0;
                    for (String line : head.split("\r\n")) {
                        if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim()); // lgtm[java/uncaught-number-format-exception] the JDK client's own header, a test fake
                    }
                    in.readNBytes(length);
                    if (calls.incrementAndGet() == 1) return; // dies unanswered
                    byte[] body = "{\"ok\":true,\"value\":\"fine\"}".getBytes(StandardCharsets.UTF_8);
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
                    out.write(body);
                    out.flush();
                }
            } catch (IOException gone) {
                // the window went
            }
        }

        /** A request's head, or null at the connection's end. */
        private static @org.jspecify.annotations.Nullable String head(InputStream in) throws IOException {
            StringBuilder b = new StringBuilder();
            int c;
            while ((c = in.read()) >= 0) {
                b.append((char) c);
                if (b.length() >= 4 && b.substring(b.length() - 4).equals("\r\n\r\n")) return b.toString();
            }
            return null;
        }

        @Override
        public void close() throws IOException {
            socket.close();
            for (Socket s : open) s.close(); // NOPMD: CloseResource, each one the fake accepted, closed here
        }
    }
}

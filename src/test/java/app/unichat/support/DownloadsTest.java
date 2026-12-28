package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DownloadsTest {
    private static final byte[] BODY = "contenido".getBytes(StandardCharsets.UTF_8);
    @TempDir Path dir;
    private HttpServer server;
    private String url;

    @BeforeEach
    void serve() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/f", ex -> {
            ex.sendResponseHeaders(200, BODY.length);
            try (var o = ex.getResponseBody()) {
                o.write(BODY);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/f";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aMatchingFileArrivesWhole() throws Exception {
        Path target = dir.resolve("sub/archivo");
        List<Double> progress = new ArrayList<>();
        Downloads.fetch(url, BODY.length, Hashes.sha256("contenido"), target, "el archivo", progress::add);
        assertEquals("contenido", Files.readString(target));
        assertEquals(1.0, progress.get(progress.size() - 1));
    }

    @Test
    void withoutASizeThereIsNoProgressAndTheHookSeesTheWholeFile() throws Exception {
        Path target = dir.resolve("archivo");
        List<Double> progress = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        Downloads.fetch(url, 0, Hashes.sha256("contenido"), target, "el archivo", progress::add, part -> {
            try {
                seen.add(Files.readString(part));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
        assertEquals(List.of(), progress);
        assertEquals(List.of("contenido"), seen);
        assertEquals("contenido", Files.readString(target));
    }

    /** A refusal's body is let go: left open, the connection stayed busy (and the server kept writing into it) for good. */
    @Test
    void aRefusalLetsItsConnectionGo() throws Exception {
        java.util.concurrent.CountDownLatch letGo = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/endless", ex -> {
            ex.sendResponseHeaders(503, 0); // a body with no end: an error page that never stops
            byte[] chunk = new byte[1 << 16];
            try (var o = ex.getResponseBody()) {
                while (true) o.write(chunk);
            } catch (IOException closedByTheClient) {
                letGo.countDown();
            }
        });
        String endless = url.replace("/f", "/endless");
        IOException e = assertThrows(IOException.class,
                () -> Downloads.fetch(endless, 0, Hashes.sha256("contenido"), dir.resolve("archivo"), "el archivo", p -> { }));
        assertEquals(I18n.t("download.http", 503, "el archivo"), e.getMessage());
        letGo.await(); // never, while the body stays open
        assertFalse(Files.exists(dir.resolve("archivo.part")));
    }

    /** A pinned file's size is exact: a server sending without end is cut off there, never left to fill the disk. */
    @Test
    void aBodyLongerThanItsPinnedSizeStopsThere() throws Exception {
        java.util.concurrent.CountDownLatch letGo = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/more", ex -> {
            ex.sendResponseHeaders(200, 0);
            byte[] chunk = new byte[1 << 16];
            try (var o = ex.getResponseBody()) {
                while (true) o.write(chunk);
            } catch (IOException closedByTheClient) {
                letGo.countDown();
            }
        });
        String more = url.replace("/f", "/more");
        IOException e = assertThrows(IOException.class,
                () -> Downloads.fetch(more, 1 << 20, Hashes.sha256("contenido"), dir.resolve("archivo"), "el archivo", p -> { }));
        assertEquals(I18n.t("download.corrupt", "el archivo"), e.getMessage());
        letGo.await(); // never, while the copy went on reading
        assertFalse(Files.exists(dir.resolve("archivo.part")));
    }

    @Test
    void aFileThatDoesntMatchLeavesNothing() {
        Path target = dir.resolve("archivo");
        assertThrows(IOException.class, () -> Downloads.fetch(url, BODY.length, Hashes.sha256("otra cosa"), target, "el archivo", p -> { }));
        assertFalse(Files.exists(target));
        assertFalse(Files.exists(dir.resolve("archivo.part")));
    }

    /** A download that stalls gives up (it held the local server's lock for good: every bridge waited on it). */
    @Test
    void aDownloadThatStallsGivesUp() throws Exception {
        java.util.concurrent.CountDownLatch never = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/stalls", ex -> {
            ex.sendResponseHeaders(200, BODY.length);
            ex.getResponseBody().write(BODY[0]); // the headers only leave with a byte of the body
            ex.getResponseBody().flush();
            try {
                never.await(); // then not a byte more
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        String stalls = url.replace("/f", "/stalls");
        try {
            IOException e = assertThrows(IOException.class, () -> Downloads.fetch(stalls, BODY.length, Hashes.sha256("contenido"),
                    dir.resolve("archivo"), "el archivo", p -> { }, part -> { }, java.time.Duration.ZERO));
            assertEquals(I18n.t("download.stalled", "el archivo"), e.getMessage());
            assertFalse(Thread.currentThread().isInterrupted(), "the caller isn't left interrupted");
            assertFalse(Files.exists(dir.resolve("archivo")));
            assertFalse(Files.exists(dir.resolve("archivo.part")));
        } finally {
            never.countDown();
        }
    }

    @Test
    void aDownloadThatKeepsComingIsntCutShort() throws Exception {
        Path target = dir.resolve("archivo");
        Downloads.fetch(url, BODY.length, Hashes.sha256("contenido"), target, "el archivo", p -> { }, part -> { },
                java.time.Duration.ofDays(1));
        assertEquals("contenido", Files.readString(target));
    }
}

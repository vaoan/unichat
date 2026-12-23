package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.service.Changes;
import app.unichat.support.PathParts;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The first sync with no snapshot is the whole account's: it goes to disk as it arrives and is taken in a room at a
 * time ({@link SyncFile}), never a tree, then becomes the snapshot with bot chats blanked; the download never stays.
 */
class WholeSyncTest {
    private @Nullable HttpServer server;
    private @Nullable MatrixChatService svc;
    private final Changes changes = new Changes();
    /**
     * Each /sync asked: its {@code since} ("" for a whole one) and whether a download, or half of one, was on disk then
     * (seen as it's asked: once answered, the download's own half is being written).
     */
    private final BlockingQueue<String> syncs = new LinkedBlockingQueue<>();
    private final CountDownLatch testOver = new CountDownLatch(1);

    private HttpServer fakeHomeserver(byte[] whole, Path download) throws IOException {
        HttpServer made = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server = made;
        made.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            if (path.endsWith("/sync")) {
                String q = ex.getRequestURI().getQuery();
                boolean since = q != null && q.contains("since=");
                syncs.add((since ? q.replaceAll(".*since=([^&]*).*", "$1") : "") + " download=" + Files.exists(download)
                        + " half=" + Files.exists(download.resolveSibling(PathParts.name(download) + ".tmp")));
                if (since) {
                    try {
                        testOver.await(); // seen what it asked for: nothing more to answer
                    } catch (InterruptedException ignored) {
                        // test ending
                    }
                    body = "{\"next_batch\":\"s2\"}".getBytes(StandardCharsets.UTF_8);
                } else {
                    body = whole;
                }
            } else if (path.contains("/pushrules")) {
                body = "{\"global\":{}}".getBytes(StandardCharsets.UTF_8);
            }
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        });
        made.setExecutor(Executors.newCachedThreadPool());
        made.start();
        return made;
    }

    @AfterEach
    void stop() throws Exception {
        testOver.countDown();
        if (svc != null) {
            svc.stop();
            Files.deleteIfExists(svc.syncCacheFile());
        }
        if (server != null) server.stop(0);
    }

    @Test
    void theWholeFirstSyncIsTakenInFromDiskAndBecomesTheSnapshotWithBotChatsBlanked() throws Exception {
        MatrixChatService s = new MatrixChatService("http://127.0.0.1:0", SyncFixture.ME, "token-whole");
        Path snapshot = s.syncCacheFile();
        Path download = snapshot.resolveSibling(PathParts.name(snapshot) + ".whole");
        Files.createDirectories(PathParts.parent(snapshot));
        Files.deleteIfExists(snapshot);
        // A run cut short left its download, or half of one, with a bot chat's messages in it.
        Files.writeString(download, "{\"next_batch\":\"old\",\"x\":\"" + SyncFixture.SECRET + "\"}");
        Path half = Files.writeString(download.resolveSibling(PathParts.name(download) + ".tmp"), "{\"x\":\"" + SyncFixture.SECRET);
        assertTrue(Files.exists(half), "a half left by a run cut short");
        HttpServer homeserver = fakeHomeserver(SyncFixture.small().json().getBytes(StandardCharsets.UTF_8), download);
        MatrixChatService service = new MatrixChatService("http://127.0.0.1:" + homeserver.getAddress().getPort(), SyncFixture.ME, "token-whole");
        svc = service;
        service.addListener(changes.listener());
        service.start();

        assertEquals(" download=false half=false", syncs.take(), "a whole sync, the leftover and its half gone before it");
        assertEquals("s1 download=false half=false", syncs.take(), "the next goes on from its token; its download is gone");
        changes.until(() -> service.chats().size() > 20);
        String saved = Files.readString(snapshot);
        assertTrue(saved.contains("hello 1.0"), "the whole sync is the snapshot");
        assertFalse(MatrixClient.JSON.readTree(saved).path("rooms").path("join").path(SyncFixture.roomId(3)).toString()
                .contains("SECRETVALUE"), "no bot chat's message reaches the disk");
        assertTrue(Present.of(service.chat(SyncFixture.roomId(1))).title().length() > 0);
    }

    /** Signing in drops every session's snapshot and download (and their halves); logging out drops this one's. */
    @Test
    void signingInAndLoggingOutLeaveNoDownloadBehind() throws Exception {
        MatrixChatService s = new MatrixChatService("http://127.0.0.1:1", SyncFixture.ME, "token-gone");
        Path snapshot = s.syncCacheFile();
        Files.createDirectories(PathParts.parent(snapshot));
        List<Path> left = List.of(snapshot, snapshot.resolveSibling(PathParts.name(snapshot) + ".tmp"),
                snapshot.resolveSibling(PathParts.name(snapshot) + ".whole"), snapshot.resolveSibling(PathParts.name(snapshot) + ".whole.tmp"));
        for (Path p : left) Files.writeString(p, SyncFixture.SECRET);
        SyncCache.drop();
        for (Path p : left) assertFalse(Files.exists(p), "signing in drops " + p.getFileName());

        for (Path p : left) Files.writeString(p, SyncFixture.SECRET);
        s.logout().get(); // its server is gone: the logout's own request fails, what's on disk goes all the same
        for (Path p : List.of(left.get(0), left.get(2), left.get(3))) assertFalse(Files.exists(p), "logging out drops " + p.getFileName());
        Files.deleteIfExists(left.get(1)); // the snapshot's own half: blanked already, and SafeFile's to clear
    }
}

package app.unichat.matrix;

import app.unichat.support.SafeFile;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * Run in a JVM of its own with a small heap ({@code SyncMemoryTest}): loads a whole /sync's snapshot from disk, then
 * refreshes it from a homeserver and takes a whole sync in from one, as the core does at start. {@code stream} is how
 * the core does it now; {@code tree} is how it did (the whole sync a tree, its bytes whole), which ran out of memory.
 * Says the heap's peak and ends with 0; out of memory, the JVM ends with 3 ({@code -XX:+ExitOnOutOfMemoryError}).
 */
final class SyncMemoryProbe {
    private SyncMemoryProbe() {}

    public static void main(String[] args) throws IOException {
        if ("write".equals(args[0])) { // the sync itself, to measure by hand
            SyncMemoryTest.ACCOUNT.write(Path.of(args[1]));
            return;
        }
        boolean tree = "tree".equals(args[0]);
        Path sync = Path.of(args[1]);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            ex.sendResponseHeaders(200, Files.size(sync));
            try (OutputStream out = ex.getResponseBody()) {
                Files.copy(sync, out);
            }
        });
        server.start();
        try {
            MatrixClient client = new MatrixClient("http://127.0.0.1:" + server.getAddress().getPort(), "token");
            SyncProcessor proc = new SyncProcessor(SyncFixture.ME);
            SyncCache cache = new SyncCache(proc, "s", SyncFixture.ME, "probe");
            String path = MatrixClient.CLIENT + "/sync";
            Duration timeout = Duration.ofMinutes(5);
            if (tree) {
                proc.replay(MatrixClient.JSON.readTree(sync.toFile()));
                Set<String> bots = new HashSet<>();
                for (MatrixRoom r : proc.rooms()) if (r.chat.bridgeBot()) bots.add(r.id);
                byte[] saved = MatrixClient.JSON.writeValueAsBytes(TreeRedaction.redact(client.get(path), bots));
                SafeFile.replace(cache.file(), saved, true);
            } else {
                try (SyncFile snapshot = SyncFile.open(sync)) {
                    proc.replay(snapshot);
                }
                client.stream(path, timeout, cache::save);
                try (SyncFile whole = cache.download(client, path, timeout)) {
                    proc.process(whole, false);
                    cache.keepDownload();
                }
            }
            System.out.println("rooms=" + proc.rooms().size() + " peakMB=" + peakHeap() / (1024 * 1024));
        } finally {
            server.stop(0);
        }
    }

    /** The most the heap's pools held at once, garbage included (an upper bound of what was needed). */
    private static long peakHeap() {
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) peak += pool.getPeakUsage().getUsed();
        }
        return peak;
    }
}

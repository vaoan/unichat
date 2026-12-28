package app.unichat.server;

import app.unichat.Present;
import com.sun.net.httpserver.HttpServer;
import java.security.NoSuchAlgorithmException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BinaryStoreTest {
    private static final byte[] BINARY = "#!/bin/sh\necho bridge\n".getBytes(StandardCharsets.UTF_8);
    private static final Manifest.Component WA = new Manifest.Component("whatsapp", "mautrix/whatsapp", "v1", "mautrix-whatsapp");

    @TempDir Path dir;
    private HttpServer server;
    private final AtomicInteger downloads = new AtomicInteger();
    /** What the fake release serves as the binary, and the sum its own sha256sums.txt gives for it. */
    @SuppressFBWarnings(value = "VO_VOLATILE_REFERENCE_TO_ARRAY", justification = "the array is replaced whole, never changed: the volatile hands the new one to the fake server's thread")
    private volatile byte[] served = BINARY;
    private volatile String publishedSum;
    /** The SHA-256 the app ships pinned for the asset (null: not pinned). */
    private volatile @Nullable String pinnedSum;

    @BeforeEach
    void fakeReleases() throws Exception {
        publishedSum = sha(BINARY);
        pinnedSum = sha(BINARY);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            byte[] body;
            if (path.endsWith("/sha256sums.txt")) {
                body = (publishedSum + "  mautrix-whatsapp-darwin-arm64\nffff  other\n").getBytes(StandardCharsets.UTF_8);
            } else if (path.endsWith("/mautrix-whatsapp-darwin-arm64")) {
                downloads.incrementAndGet();
                body = served;
            } else {
                ex.sendResponseHeaders(404, -1);
                ex.close();
                return;
            }
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private BinaryStore store() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        return new BinaryStore(dir, Platform.MAC_ARM64, c -> base + "/" + c.repo() + "/" + c.tag(), c -> pinnedSum);
    }

    @Test
    void installsVerifiedExecutableOnce() throws Exception {
        BinaryStore store = store();
        assertFalse(store.isInstalled(WA));
        Path bin = store.install(WA);
        assertArrayEquals(BINARY, Files.readAllBytes(bin));
        assertTrue(Files.isExecutable(bin));
        assertTrue(store.isInstalled(WA));
        store.install(WA);
        assertEquals(1, downloads.get(), "already installed at that version: no second download");
    }

    @Test
    void newVersionInManifestIsDownloadedAgain() throws Exception {
        store().install(WA);
        Manifest.Component newer = new Manifest.Component("whatsapp", "mautrix/whatsapp", "v2", "mautrix-whatsapp");
        assertFalse(store().isInstalled(newer));
        store().install(newer);
        assertEquals(2, downloads.get());
    }

    @Test
    void aBridgeUnichatBuiltCountsAsInstalledOnlyFromThatBuild() throws Exception {
        // The person's Mac has mautrix's own v0.7.7: the patched one from natives-2 must replace it.
        Manifest m = Manifest.parse("""
                discord=mautrix/discord@v0.7.7:mautrix-discord
                NATIVES=vaoan/unichat@natives-2
                NATIVES_ALL=discord
                """);
        BinaryStore store = new BinaryStore(dir, Platform.MAC_ARM64, m);
        Files.write(store.path("discord"), BINARY);
        assertTrue(store.path("discord").toFile().setExecutable(true, true));
        Files.writeString(dir.resolve("discord.version"), "v0.7.7");
        assertFalse(store.isInstalled(Present.of(m.bridge("discord"))), "the official v0.7.7 is not Unichat's build");
        Files.writeString(dir.resolve("discord.version"), "v0.7.7+natives-2");
        assertTrue(store.isInstalled(Present.of(m.bridge("discord"))));
    }

    @Test
    void anInstallRecordsTheVersionItWasGiven() throws Exception {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        BinaryStore store = new BinaryStore(dir, Platform.MAC_ARM64, c -> base + "/x", c -> pinnedSum, c -> c.tag() + "+natives-2");
        store.install(WA);
        assertEquals("v1+natives-2", Files.readString(dir.resolve("whatsapp.version")));
        assertTrue(store.isInstalled(WA));
        assertFalse(store().isInstalled(WA), "another build of v1");
    }

    @Test
    void aHomeserverCopiedFromThePackageCountsAsInstalled() throws Exception {
        Path shipped = Files.write(dir.resolve("shipped"), BINARY);
        BinaryStore store = new BinaryStore(dir.resolve("bin"), Platform.MAC_ARM64, c -> "http://127.0.0.1:1", c -> null);
        store.installBundled("tuwunel", shipped, "v1.9.4");
        // A later package without it falls back to install(): the copy there is used, nothing downloaded.
        assertEquals(store.path("tuwunel"), store.install(new Manifest.Component("tuwunel", "", "v1.9.4", "tuwunel")));
    }

    /**
     * Another build of the same version in a newer package replaces the copy: by its version alone, one copied by hand
     * (TUWUNEL_BIN, -Dunichat.tuwunelBin, never pinned) stayed for good once the package carried the pinned build of it.
     * The same package's copy, unchanged, isn't copied again at each start.
     */
    @Test
    void anotherBuildOfTheSameVersionInThePackageReplacesTheCopy() throws Exception {
        BinaryStore store = new BinaryStore(dir.resolve("bin"), Platform.MAC_ARM64, c -> "http://127.0.0.1:1", c -> null);
        Path byHand = Files.write(dir.resolve("by-hand"), BINARY);
        store.installBundled("tuwunel", byHand, "v2.1.1");
        Path packaged = Files.write(dir.resolve("packaged"), "the pinned build".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        store.installBundled("tuwunel", packaged, "v2.1.1");
        assertEquals("the pinned build", Files.readString(store.path("tuwunel")));
        java.nio.file.attribute.FileTime copied = Files.getLastModifiedTime(store.path("tuwunel"));
        Files.setLastModifiedTime(store.path("tuwunel"), java.nio.file.attribute.FileTime.fromMillis(1000));
        store.installBundled("tuwunel", packaged, "v2.1.1");
        assertEquals(java.nio.file.attribute.FileTime.fromMillis(1000), Files.getLastModifiedTime(store.path("tuwunel")),
                "copied again though nothing changed (was " + copied + ")");
    }

    /** A copy that can't be made (here the package holds a folder by that name) installs nothing, not even a temp file. */
    @Test
    void aBundledCopyThatFailsInstallsNothing() throws Exception {
        Path shipped = Files.createDirectories(dir.resolve("shipped"));
        Path bin = dir.resolve("bin");
        BinaryStore store = new BinaryStore(bin, Platform.MAC_ARM64, c -> "http://127.0.0.1:1", c -> null);
        assertThrows(IOException.class, () -> store.installBundled("tuwunel", shipped, "v1.9.4"));
        try (var left = Files.list(bin)) {
            assertEquals(java.util.List.of(), left.toList());
        }
    }

    @Test
    void checksumMismatchInstallsNothing() {
        pinnedSum = "0".repeat(64);
        IOException e = assertThrows(IOException.class, () -> store().install(WA));
        assertTrue(Present.of(e.getMessage()).contains("dañado"), e.getMessage());
        assertNothingInstalled();
    }

    @Test
    void aSwappedBinaryIsRefusedEvenWhenItsReleaseVouchesForIt() throws Exception {
        // Whoever can edit the release replaces the binary and its sha256sums.txt line together.
        served = "#!/bin/sh\necho tampered\n".getBytes(StandardCharsets.UTF_8);
        publishedSum = sha(served);
        IOException e = assertThrows(IOException.class, () -> store().install(WA));
        assertTrue(Present.of(e.getMessage()).contains("dañado"), e.getMessage());
        assertNothingInstalled();
    }

    @Test
    void anAssetWithNoPinnedHashIsNeverDownloaded() {
        pinnedSum = null;
        IOException e = assertThrows(IOException.class, () -> store().install(WA));
        assertTrue(Present.of(e.getMessage()).contains("mautrix-whatsapp-darwin-arm64"), e.getMessage());
        assertEquals(0, downloads.get());
        assertNothingInstalled();
    }

    private void assertNothingInstalled() {
        assertFalse(Files.exists(dir.resolve("whatsapp")));
        assertFalse(Files.exists(dir.resolve("whatsapp.part")));
        assertFalse(Files.exists(dir.resolve("whatsapp.version")));
    }

    private static String sha(byte[] b) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }
}

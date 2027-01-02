package app.unichat.codec;

import app.unichat.Present;
import app.unichat.support.PinnedTool;
import app.unichat.support.Downloads;
import app.unichat.support.PathParts;
import com.sun.net.httpserver.HttpServer;
import java.security.NoSuchAlgorithmException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FfmpegTest {
    @TempDir Path dir;

    /** With none on the PATH nor downloaded, the person's own in a usual folder (~/.local/bin among them) is used. */
    @Test
    void oneInTheUsualFoldersIsUsedWhenNoneIsOnThePathNorDownloaded() throws Exception {
        String before = System.getProperty("user.home");
        try {
            System.setProperty("user.home", dir.toString());
            Path own = Files.writeString(Files.createDirectories(dir.resolve(".local/bin"))
                    .resolve(app.unichat.support.Os.windows() ? "ffmpeg.exe" : "ffmpeg"), "#!/bin/sh\n");
            assertTrue(own.toFile().setExecutable(true));
            Path found = Ffmpeg.notOnPath(dir.resolve("not-downloaded"));
            assertNotNull(found, "the user's own (or Homebrew's, looked in before it)");
            assertEquals(app.unichat.support.BundledTools.inUsualFolders(own.getFileName().toString()), found, "the usual folders, in their order");
            Path pinned = Files.writeString(dir.resolve("pinned-ffmpeg"), "#!/bin/sh\n");
            assertTrue(pinned.toFile().setExecutable(true));
            assertEquals(pinned, Ffmpeg.notOnPath(pinned), "the pinned one downloaded comes first");
        } finally {
            System.setProperty("user.home", before);
        }
    }
    private HttpServer server;
    @SuppressFBWarnings(value = "VO_VOLATILE_REFERENCE_TO_ARRAY", justification = "the array is replaced whole, never changed: the volatile hands the new one to the fake server's thread")
    private volatile byte[] served = new byte[0];

    @BeforeEach
    void serve() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/z", ex -> {
            ex.sendResponseHeaders(200, served.length);
            try (var o = ex.getResponseBody()) {
                o.write(served);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        System.clearProperty("unichat.ffmpeg");
    }

    private PinnedTool build(byte[] zip, String entry) throws NoSuchAlgorithmException {
        served = zip;
        return new PinnedTool("http://127.0.0.1:" + server.getAddress().getPort() + "/z", zip.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(zip)), entry);
    }

    private static byte[] zip(String name, String content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bytes)) {
            z.putNextEntry(new ZipEntry("otro/LEEME.txt"));
            z.write("nada".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(name));
            z.write(content.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return bytes.toByteArray();
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void itInstallsOnlyThatProgramWhereItWasAskedAndTriesIt() throws Exception {
        Path target = dir.resolve("tools/ffmpeg");
        Path got = Ffmpeg.install(build(zip("carpeta/bin/ffmpeg", "#!/bin/sh\nexit 0\n"), "/bin/ffmpeg"), target, p -> { });
        assertEquals(target, got);
        assertTrue(Files.isExecutable(target));
        try (Stream<Path> stream = Files.list(dir.resolve("tools"))) {
            assertEquals(List.of("ffmpeg"), stream.map(PathParts::name).toList(), "the zip is gone");
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aBuildThatDoesntRunIsNotKept() throws Exception {
        Path target = dir.resolve("tools/ffmpeg");
        assertThrows(IOException.class, () -> Ffmpeg.install(build(zip("ffmpeg", "#!/bin/sh\nexit 3\n"), "ffmpeg"), target, p -> { }));
        assertFalse(Files.exists(target));
    }

    @Test
    void aZipWithoutTheProgramSaysSoAndNothingEscapes() throws Exception {
        Path target = dir.resolve("tools/ffmpeg");
        assertThrows(IOException.class, () -> Ffmpeg.install(build(zip("../../malo", "x"), "/bin/ffmpeg"), target, p -> { }));
        assertFalse(Files.exists(target));
        assertFalse(Files.exists(Present.of(dir.getParent()).resolve("malo")));
    }

    @Test
    void theAutomaticInstallFollowsTheSetting() throws Exception {
        System.setProperty("unichat.ffmpeg", dir.resolve("no-existe").toString());
        Ffmpeg.setAutoInstall(false);
        try {
            assertNull(Ffmpeg.find());
            assertNull(Ffmpeg.whenNeeded(p -> { }), "off: nothing is downloaded");
            assertThrows(WebmStickers.NoConverter.class, () -> WebmStickers.toWebp(Files.writeString(dir.resolve("s.webm"), "x"), dir.resolve("s.webp"), p -> { }));
        } finally {
            Ffmpeg.setAutoInstall(true);
        }
    }

    @Test
    void theDownloadKeepsWorkingForWhisperToo() throws Exception {
        byte[] body = zip("a", "b");
        PinnedTool b = build(body, "a");
        Downloads.fetch(b.url(), b.size(), b.sha256(), dir.resolve("m.bin"), "el modelo de voz", p -> { });
        assertEquals(body.length, Files.size(dir.resolve("m.bin")));
    }
}

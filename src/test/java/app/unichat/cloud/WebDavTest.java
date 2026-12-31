package app.unichat.cloud;

import app.unichat.CountedReads;
import app.unichat.Present;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebDavTest {
    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path dir;

    @Test
    void aFileComesDownIntoAFileNeverWholeInMemory() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            byte[] video = app.unichat.SeededBytes.noise(300_000, 3);
            cloud.put("Unichat/Media/Ana/video [1].mp4", video);
            StorageDownloads.check(dav, "Unichat/Media/Ana/video [1].mp4", video, dir);
        }
    }
    @Test
    void aFileLargerThanAskedIsRefusedBeforeItsRead() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            cloud.put("Unichat/Settings/big.json", new byte[2048]);
            assertThrows(Storage.TooLarge.class, () -> dav.get("Unichat/Settings/big.json", 1024));
            assertThrows(Storage.TooLarge.class, () -> dav.get("Unichat/Settings/big.json", dir.resolve("big"), 1024));
            assertFalse(cloud.asked.stream().anyMatch(r -> r.startsWith("GET ")), "never downloaded: " + cloud.asked);
            assertFalse(java.nio.file.Files.exists(dir.resolve("big")));
            assertEquals(2048, Present.of(dav.get("Unichat/Settings/big.json", 4096)).length);
            assertNull(dav.get("Unichat/Settings/none.json", 4096));
        }
    }

    /**
     * Over plain http every request asks for HTTP/1.1, never offering HTTP/2 ("Upgrade: h2c"): a WebDAV on the person's
     * PC never answered one that did, and every cloud test waited 30 s and failed (2026-12-31). FakeDav refuses it.
     */
    @Test
    void everyRequestIsPlainHttp11() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            dav.check();
            StorageListing.check(dav);
            StorageMoving.check(dav);
            StorageDeleting.check(dav);
            assertEquals(0, cloud.upgradesOffered.get());
        }
    }

    @Test
    void aFolderIsListed() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            StorageListing.check(new WebDav(cloud.url(), "u", "p"));
        }
    }

    @Test
    void aFileAndAFolderAreDeleted() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            StorageDeleting.check(new WebDav(cloud.url(), "u", "p"));
        }
    }

    @Test
    void aFileAndAFolderAreMovedOnTheServer() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            StorageMoving.check(new WebDav(cloud.url(), "u", "p"));
        }
    }

    @Test
    void aFolderIsListedFromWholeAddressesToo() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            cloud.wholeHrefs = true;
            StorageListing.check(new WebDav(cloud.url(), "u", "p"));
        }
    }

    @Test
    void foldersFilesAndWhetherTheyChanged() throws Exception {
        try (FakeDav cloud = new FakeDav("yo@correo.com", "clave")) {
            WebDav dav = new WebDav(cloud.url(), "yo@correo.com", "clave");
            dav.check();
            assertFalse(dav.exists("Unichat/Media/Dann Serna/foto [abc].jpg"));
            dav.mkdirs("Unichat/Media/Dann Serna");
            assertTrue(cloud.dirs.containsAll(java.util.List.of("Unichat", "Unichat/Media", "Unichat/Media/Dann Serna")));
            dav.put("Unichat/Media/Dann Serna/foto [abc].jpg", "f".getBytes(StandardCharsets.UTF_8));
            assertTrue(dav.exists("Unichat/Media/Dann Serna/foto [abc].jpg"), "names with spaces and brackets");
            assertArrayEquals("f".getBytes(StandardCharsets.UTF_8), dav.get("Unichat/Media/Dann Serna/foto [abc].jpg"));
            assertNull(dav.get("nada.txt"));
            String before = dav.stamp("Unichat/Media/Dann Serna/foto [abc].jpg");
            cloud.put("Unichat/Media/Dann Serna/foto [abc].jpg", "g".getBytes(StandardCharsets.UTF_8));
            assertNotEquals(before, dav.stamp("Unichat/Media/Dann Serna/foto [abc].jpg"), "a new version is told apart");
            assertNull(dav.stamp("nada.txt"));
        }
    }

    @Test
    void aWrongPasswordSaysSo() throws Exception {
        try (FakeDav cloud = new FakeDav("yo@correo.com", "clave")) {
            IOException e = assertThrows(IOException.class, () -> new WebDav(cloud.url(), "yo@correo.com", "otra").check());
            assertEquals(app.unichat.support.I18n.t("cloud.error.login"), e.getMessage());
        }
    }

    @Test
    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    void aServerThatNeverAnswersEndsInAFailureNotAHang() throws Exception {
        try (java.net.ServerSocket silent = new java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())) {
            // It takes the connection and never says a word (pCloud's WebDAV with two-step verification on did this).
            WebDav dav = new WebDav("http://127.0.0.1:" + silent.getLocalPort() + "/dav", "u", "p", java.time.Duration.ofNanos(1));
            IOException e = assertThrows(IOException.class, dav::check);
            assertEquals(app.unichat.support.I18n.t("cloud.error.noAnswer"), e.getMessage());
        }
    }

    @Test
    void itSaysAFilesSize() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            dav.put("a.jpg", "12345".getBytes(StandardCharsets.UTF_8));
            assertEquals(new Storage.RemoteFile(5, null, null), dav.info("a.jpg"), "WebDAV gives the size, no checksum");
            assertNull(dav.info("nada.jpg"));
        }
    }

    /** A size that isn't a number is a broken answer: an IOException, which the callers handle and try again. */
    @Test
    void aSizeThatIsntANumberIsAnIoError() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            dav.put("a.jpg", "12345".getBytes(StandardCharsets.UTF_8));
            cloud.sizeSaid = "cinco";
            assertThrows(IOException.class, () -> dav.info("a.jpg"));
        }
    }

    @Test
    void aServersAnswerIsReadInLinearTimeWhateverItHolds() {
        // A tag that never closes made each pattern scan to the end of the answer again from every one of them.
        CountedReads open = new CountedReads("<d:href ".repeat(5_000));
        assertEquals(java.util.List.of(), WebDav.hrefs(open));
        assertTrue(open.perChar() < 20, "each char read a few times: " + open.perChar());
        CountedReads props = new CountedReads("<d:getetag ".repeat(5_000));
        assertNull(WebDav.prop(props, "getetag"));
        assertEquals(java.util.List.of("/dav/a b.txt", "/dav/x&y"), WebDav.hrefs(
                "<d:response><d:href>/dav/a b.txt</d:href></d:response><D:href lang=\"x\">/dav/x&amp;y</D:href>"));
        assertEquals("\"x\"", WebDav.prop("<d:getetag>\"x\"</d:getetag>", "getetag"));
        assertTrue(props.perChar() < 20, "each char read a few times: " + props.perChar());
    }
}

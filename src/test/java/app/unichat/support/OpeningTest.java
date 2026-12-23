package app.unichat.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opening files and folders with the system's apps. */
class OpeningTest {
    @TempDir
    Path dir;
    private final Opening.Opener before = Opening.opener();

    private final Opening.Browser browserBefore = Opening.browser();

    @AfterEach
    void back() {
        Opening.openWith(before);
        Opening.browseWith(browserBefore);
    }

    @Test
    void withoutAwtEachSystemOpensWithItsOwnCommand() {
        Path f = dir.resolve("a b.txt");
        assertEquals(java.util.List.of("open", f.toString()), OsAs.on("Mac OS X", () -> Opening.openCommand(f)));
        assertEquals(java.util.List.of("rundll32", "url.dll,FileProtocolHandler", f.toString()),
                OsAs.on("Windows 11", () -> Opening.openCommand(f)));
        assertEquals(java.util.List.of("xdg-open", f.toString()), OsAs.on("Linux", () -> Opening.openCommand(f)));
    }

    @Test
    void aBrowserThatFailsIsQuiet() throws Exception {
        Opening.browseWith(uri -> { throw new IOException("no browser"); });
        Opening.web("https://example.com/");
        java.awt.EventQueue.invokeAndWait(() -> { }); // it ran, and nothing was thrown out of AWT's thread
        assertTrue(Opening.webAddress("  https://example.com/x ").isPresent(), "spaces around it are fine");
        assertTrue(Opening.webAddress(null).isEmpty());
        assertTrue(Opening.webAddress("https://exa mple.com").isEmpty(), "not an address");
        assertTrue(Opening.webAddress("https:///no-host").isEmpty());
    }

    @Test
    void onlyWebPagesReachTheBrowser() throws Exception {
        java.util.List<String> opened = new java.util.concurrent.CopyOnWriteArrayList<>();
        Opening.browseWith(uri -> opened.add(uri.toString()));
        Opening.web("file:///etc/passwd");
        Opening.web("smb://host/share");
        Opening.web("https://example.com/a");
        java.awt.EventQueue.invokeAndWait(() -> { }); // after what was queued before it
        assertEquals(java.util.List.of("https://example.com/a"), opened);
    }

    @Test
    void aFolderThatCannotOpenSaysSo() throws Exception {
        CompletableFuture<Void> failed = new CompletableFuture<>();
        Opening.openWith(p -> { throw new IOException("no file manager"); });
        Opening.folder(dir.resolve("logs"), () -> failed.complete(null));
        failed.get();
        assertTrue(Files.isDirectory(dir.resolve("logs")), "a missing folder is made first");
    }

    @Test
    void aFileGoesToTheSystemsApp() throws Exception {
        CompletableFuture<Path> opened = new CompletableFuture<>();
        Opening.openWith(opened::complete);
        Path f = dir.resolve("a.pdf");
        Opening.file(f, () -> opened.completeExceptionally(new AssertionError("it opened")));
        assertEquals(f, opened.get());
    }

    @Test
    void aFileThatCannotOpenSaysSo() throws Exception {
        CompletableFuture<Void> failed = new CompletableFuture<>();
        Opening.openWith(p -> { throw new IOException("no app for it"); });
        Opening.file(dir.resolve("a.xyz"), () -> failed.complete(null));
        failed.get();
    }
}

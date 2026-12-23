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

    @AfterEach
    void back() { Opening.openWith(before); }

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

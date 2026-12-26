package app.unichat.service;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.DoubleConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A picture protected against AI goes to the chat from the core: protected there, then sent through the session's queue. */
class FileSendingsTest {
    @TempDir Path dir;

    private final ImageProtection before = Core.protection();
    private final CompletableFuture<Void> going = new CompletableFuture<>();
    private final MockChatService svc = new MockChatService() {
        @Override
        public CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, SendAs as, DoubleConsumer progress) {
            return going;
        }
    };

    /** A protection that holds its end until the test gives it, and says what it was asked. */
    private static final class Held implements ImageProtection {
        final CompletableFuture<@Nullable Path> end = new CompletableFuture<>();
        final boolean busy;
        /** Its start refuses as another window's start does, that came first (its status still idle when looked at). */
        volatile boolean refuses;
        volatile @Nullable Path in;
        volatile @Nullable Path out;
        volatile @Nullable ProtectionLevel level;

        Held(boolean busy) { this.busy = busy; }

        @Override public Protection status() {
            return busy ? new Protection(Protection.Phase.PROTECTING, "a.png", ProtectionLevel.LIGHT, null, 0.5, 1, null) : Protection.IDLE;
        }
        @Override public void addListener(Runnable l) { /* the test reads it */ }
        @Override public void removeListener(Runnable l) { /* the test reads it */ }
        @Override public CompletableFuture<@Nullable Path> start(Path from, Path to, ProtectionLevel l) {
            if (refuses) return CompletableFuture.failedFuture(new IllegalStateException(app.unichat.support.I18n.t("cloak.busy")));
            in = from;
            out = to;
            level = l;
            return end;
        }
        @Override public void cancel() { end.complete(null); }
        @Override public void dismiss() { /* nothing shown */ }
        @Override public boolean canInstall() { return true; }
        @Override public boolean installed() { return true; }
        @Override public long downloadMb() { return 0; }
    }

    @AfterEach
    void clean() {
        Core.use(before);
        UploadQueue.of(svc).cancel();
        going.complete(null);
        UploadQueue.forget(svc);
        svc.stop();
    }

    @Test
    void aPictureIsProtectedInTheCoreThenGoesUpAsAFile() throws Exception {
        Held p = new Held(false);
        Core.use(p);
        Path picture = Files.writeString(dir.resolve("vacaciones.jpg"), "x");
        FileSendings.queueOf(svc).protectAndSend("!family:demo", picture, ProtectionLevel.STRONG).get();
        assertEquals(picture, p.in);
        assertEquals(ProtectionLevel.STRONG, p.level);
        Path out = Present.of(p.out);
        assertTrue(out.startsWith(Core.preferences().dir().resolve("cache").resolve("sending")), "with the photos made for sending: " + out);
        assertEquals("vacaciones.png", String.valueOf(out.getFileName()), "under the picture's own name, as a PNG");
        assertTrue(UploadQueue.of(svc).status().idle(), "nothing goes up until it's protected");
        p.end.complete(out);
        assertEquals(new UploadQueue.Upload("!family:demo", out, null, SendAs.DOCUMENT), UploadQueue.of(svc).status().current(),
                "protected, it goes up as a file through the session's queue, whatever window asked");
    }

    @Test
    void oneCancelledOrFailedSendsNothing() throws Exception {
        Held p = new Held(false);
        Core.use(p);
        FileSendings.queueOf(svc).protectAndSend("!family:demo", Files.writeString(dir.resolve("a.jpg"), "x"), ProtectionLevel.LIGHT).get();
        p.cancel();
        assertTrue(UploadQueue.of(svc).status().idle(), "the bar says why: nothing is sent");
    }

    @Test
    void aSecondWhileOneIsProtectedIsRefused() throws Exception {
        Held p = new Held(true);
        Core.use(p);
        ExecutionException e = assertThrows(ExecutionException.class, () -> FileSendings.queueOf(svc)
                .protectAndSend("!family:demo", Files.writeString(dir.resolve("b.jpg"), "x"), ProtectionLevel.LIGHT).get());
        assertEquals(app.unichat.support.I18n.t("cloak.busy"), Present.message(e));
        assertNull(p.in, "nothing started");
        assertTrue(UploadQueue.of(svc).status().idle(), "nothing goes up");
    }

    /** Two windows at once: the second's start is refused even though the status was idle when looked at, and it's told so. */
    @Test
    void aSecondStartedAsTheFirstStartsIsRefusedNotTakenForDone() throws Exception {
        Held p = new Held(false);
        p.refuses = true;
        Core.use(p);
        ExecutionException e = assertThrows(ExecutionException.class, () -> FileSendings.queueOf(svc)
                .protectAndSend("!family:demo", Files.writeString(dir.resolve("c.jpg"), "x"), ProtectionLevel.LIGHT).get());
        assertEquals(app.unichat.support.I18n.t("cloak.busy"), Present.message(e));
    }
}

package app.unichat;

import app.unichat.service.ChatService;
import app.unichat.service.FileSendings;
import app.unichat.service.MockChatService;
import app.unichat.service.SendAs;
import app.unichat.service.UploadQueue;
import app.unichat.service.WindowSide;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The harness that puts a test's window over the wire leaves nothing of the test going after it. */
class OverTheWireTest {
    @Test
    @SuppressWarnings("NullAway") // the harness's end reads nothing of JUnit's context
    void aTestsBatchStopsWithItsLinks(@TempDir Path dir) throws Exception {
        CompletableFuture<Void> going = new CompletableFuture<>();
        MockChatService svc = new MockChatService() {
            @Override
            public CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, SendAs as,
                                                          DoubleConsumer progress) {
                return going;
            }
        };
        Path file = Files.writeString(dir.resolve("nota.txt"), "hola");
        try {
            OverTheWire.on();
            ChatService window = WindowSide.of(svc);
            FileSendings.of(window).addAll(List.of(new UploadQueue.Upload("!family:demo", file, null, SendAs.DOCUMENT)));
            assertEquals(file, Present.of(UploadQueue.of(svc).status().current()).file(), "the window's file is in the core's queue");
        } finally {
            new OverTheWire().afterEach(null); // the test's end, as the harness runs it
        }
        try {
            assertTrue(UploadQueue.of(svc).stopped(), "its links closed, the test's batch is tried no more");
        } finally {
            going.complete(null);
            UploadQueue.forget(svc);
            svc.stop();
        }
    }
}

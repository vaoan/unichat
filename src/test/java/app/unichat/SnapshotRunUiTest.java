package app.unichat;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A snapshot run, its picture out, ends through its {@link SnapshotEnd}: the quit asked, halted only once exiting hangs. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SnapshotRunUiTest {
    @TempDir Path dir;

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    @Test
    void thePictureOutItQuitsAndIsHaltedOnlyOnceExitingHangs() throws Exception {
        CountDownLatch quitAsked = new CountDownLatch(1);
        CountDownLatch halted = new CountDownLatch(1);
        SnapshotEnd end = new SnapshotEnd(Duration.ofDays(1), Duration.ZERO, halted::countDown);
        Path png = dir.resolve("shot.png");
        FxWait.onFx(() -> new SnapshotRun(null, id -> false, new Scene(new javafx.scene.layout.Pane(), 200, 100), quitAsked::countDown,
                null, end).start(png.toString()));
        quitAsked.await();
        assertTrue(Files.size(png) > 0, "the picture before the quit");
        end.exiting(); // the quit reached its exit, and exiting hangs
        halted.await();
    }
}

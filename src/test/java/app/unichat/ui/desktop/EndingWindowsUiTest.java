package app.unichat.ui.desktop;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A program starting again goes without its windows first: while the JVM ends, JavaFX's own shutdown hook takes the
 * drawing away, and a window still up took clicks it could no longer draw (NullPointerException at every mouse move:
 * "GraphicsPipeline.getPipeline() is null"). Headless.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EndingWindowsUiTest {
    private final List<Stage> opened = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> opened.forEach(Stage::close));
    }

    private Stage shown() throws InterruptedException {
        return FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new StackPane(), 200, 150));
            opened.add(s);
            s.show();
            return s;
        });
    }

    @Test
    void everyWindowIsHiddenBeforeItReturns() throws Exception {
        Stage a = shown();
        Stage b = shown();
        assertTrue(EndingWindows.hideAll(Duration.ofMinutes(1)), "done in time");
        assertFalse(a.isShowing(), "no window left to take a click");
        assertFalse(b.isShowing());
    }

    /** A window whose own hiding throws (its onHidden) never keeps the others up (the review). */
    @Test
    void oneWindowThatThrowsAsItHidesLeavesNoOtherUp() throws Exception {
        Stage throwing = shown();
        Stage after = shown();
        FxWait.onFx(() -> throwing.setOnHidden(e -> {
            throw new IllegalStateException("its own cleanup failed");
        }));
        Thread.UncaughtExceptionHandler was = FxWait.fx(() -> Thread.currentThread().getUncaughtExceptionHandler());
        FxWait.onFx(() -> Thread.currentThread().setUncaughtExceptionHandler((t, e) -> { }));
        try {
            EndingWindows.hideAll(Duration.ofMinutes(1));
        } finally {
            FxWait.onFx(() -> Thread.currentThread().setUncaughtExceptionHandler(was));
        }
        assertFalse(after.isShowing(), "the window after it hidden too");
        assertFalse(throwing.isShowing());
    }

    @Test
    void onTheFxThreadItHidesThemThere() throws Exception {
        Stage a = shown();
        assertTrue(FxWait.fx(() -> EndingWindows.hideAll(Duration.ofMinutes(1))), "an error on the FX thread starts again from there");
        assertFalse(a.isShowing());
    }

    @Test
    void aStuckFxThreadIsWaitedForOnlyUntilTheDeadline() throws Exception {
        Stage a = shown();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch held = new CountDownLatch(1);
        Platform.runLater(() -> {
            held.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            held.await();
            assertFalse(EndingWindows.hideAll(Duration.ZERO), "the window not answering: starting again goes on without it");
        } finally {
            release.countDown();
        }
        FxWait.until("hidden once the FX thread is free", () -> !a.isShowing());
    }
}

package app.unichat.ui;

import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What drawing needs that its rows don't bring is asked off the UI thread and drawn on it: the answer, or what the ask
 * threw, and the redraw counted until then, however the ask ended (an Error left tests waiting for good).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FxAskUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void theAnswerOrWhatItThrewIsDrawnOnTheUiThreadAskedOffIt() throws InterruptedException {
        List<String> seen = new CopyOnWriteArrayList<>();
        FxAsk.then(() -> {
            seen.add("asked on " + (Platform.isFxApplicationThread() ? "the UI thread" : "another"));
            return "hola";
        }, a -> seen.add(a + " drawn on " + (Platform.isFxApplicationThread() ? "the UI thread" : "another")), e -> seen.add("failed"));
        FxWait.settled();
        assertEquals(List.of("asked on another", "hola drawn on the UI thread"), seen);
        seen.clear();
        FxAsk.then(() -> {
            throw new IllegalStateException("late");
        }, a -> seen.add("drawn"), e -> seen.add(e.getMessage() + (Platform.isFxApplicationThread() ? " on the UI thread" : "")));
        FxWait.settled();
        assertEquals(List.of("late on the UI thread"), seen);
    }

    @Test
    void anAskThatThrewAnErrorStillEndsItsRedraw() throws InterruptedException {
        List<String> seen = new CopyOnWriteArrayList<>();
        int before = Redraws.PENDING.get();
        FxAsk.then(() -> {
            throw new AssertionError("an Error, not an exception");
        }, a -> seen.add("drawn"), e -> seen.add("failed"));
        FxWait.settled(); // waits for it: before, it never ended
        assertEquals(before, Redraws.PENDING.get());
        assertTrue(seen.isEmpty(), "nothing drawn: " + seen);
    }
}

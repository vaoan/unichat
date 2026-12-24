package app.unichat.ui;

import app.unichat.Present;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The test helper itself: a wait inside a wait's condition fails at once, never hangs to JUnit's limit; settling waits for
 * the layout of every redraw a layout asked for.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FxWaitUiTest {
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

    @Test
    void settledInsideAnUntilsConditionFailsSayingWhy() {
        FxWait.OnFxThread e = assertThrows(FxWait.OnFxThread.class, () -> FxWait.until("the list", () -> {
            FxWait.settled();
            return true;
        }));
        assertTrue(Present.of(e.getMessage()).contains("look, don't wait"), e.getMessage());
    }

    /**
     * A layout that asks for a redraw, whose run changes the layout again (the message box going beside its buttons when
     * the window widens): settled returns only once a pulse has laid out the last one. It returned when the redraw asked
     * in its last pulse had already run by its last look (nothing waiting), and the test read the half-moved screen
     * ({@code NotificationOpenUiTest}: the frame still stacked's height, the text already beside the buttons).
     */
    @Test
    void settledWaitsForTheLayoutOfARedrawItsLastPulseAskedFor() throws Exception {
        int rounds = 20;
        int[] redrawn = {0};
        int[] laidOut = {-1}; // the redraws laid out so far
        FxCoalescer[] redraw = new FxCoalescer[1];
        Stage stage = FxWait.fx(() -> {
            Region chain = new Region() {
                @Override protected void layoutChildren() {
                    laidOut[0] = redrawn[0];
                    if (redrawn[0] < rounds) redraw[0].request();
                }
            };
            redraw[0] = new FxCoalescer(() -> {
                redrawn[0]++;
                chain.requestLayout();
            });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new StackPane(chain), 100, 100));
            s.show();
            return s;
        });
        try {
            FxWait.settled();
            assertEquals(rounds, FxWait.fx(() -> laidOut[0]), "the redraws laid out when settled returned");
        } finally {
            FxWait.onFx(stage::close);
        }
    }
}

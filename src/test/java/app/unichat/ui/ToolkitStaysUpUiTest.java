package app.unichat.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Closing a test's last window never ends the toolkit ({@link LeftoverWindows}, before every test): a class that started
 * it without saying so ran first on its own, closed its window, and every UI test after it waited three minutes for a
 * toolkit that was gone. This class doesn't say so either.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ToolkitStaysUpUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started it
        }
    }

    @Test
    void closingTheLastWindowLeavesTheToolkitRunning() throws Exception {
        FxWait.onFx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new Pane(), 10, 10));
            s.show();
            s.close();
        });
        boolean[] ran = {false};
        FxWait.onFx(() -> ran[0] = true); // a toolkit that ended never runs it: the test's time runs out
        assertTrue(ran[0], "the toolkit still runs what it's given");
    }
}

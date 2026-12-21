package app.unichat.ui;

import javafx.application.Platform;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Closing a test's last window never ends the toolkit ({@link LeftoverWindows}, before every test): a class that started
 * it without saying so ran first on its own, closed its window, and every UI test after it waited three minutes for a
 * toolkit that was gone.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ToolkitStaysUpUiTest {
    @BeforeAll
    static void asIfNoTestHadSaidSo() throws InterruptedException {
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started it
        }
        Platform.setImplicitExit(true); // the toolkit's own default
    }

    @AfterAll
    static void back() {
        Platform.setImplicitExit(false);
    }

    @Test
    void closingTheLastWindowLeavesTheToolkitRunning() {
        assertFalse(Platform.isImplicitExit());
    }
}

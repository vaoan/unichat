package app.unichat.ui;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On Windows the headless UI thread has OLE before a test runs, as Glass's Windows platform gives its own (GStreamer needs it). */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
@EnabledOnOs(OS.WINDOWS)
class WindowsFxThreadUiTest {
    /** JavaFX started here by hand, by none of the tests' helpers: what gives its thread OLE is the extension alone. */
    @BeforeAll
    static void javaFx() throws InterruptedException {
        try {
            java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
            javafx.application.Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // started by an earlier test of the run
        }
        javafx.application.Platform.setImplicitExit(false);
    }

    @Test
    void theUiThreadHasOleBeforeTheTestRuns() throws Exception {
        assertTrue(WindowsFxThread.done(), "initialized once JavaFX is up");
        // Asked again on the same thread, OLE answers S_FALSE: it was initialized there already.
        assertEquals(1, FxWait.fx(() -> WindowsFxThread.Ole32.LIB.OleInitialize(com.sun.jna.Pointer.NULL)));
        FxWait.onFx(WindowsFxThread.Ole32.LIB::OleUninitialize); // the count that second call added, taken back
    }
}

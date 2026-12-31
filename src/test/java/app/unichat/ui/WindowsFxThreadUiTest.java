package app.unichat.ui;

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
    @Test
    void theUiThreadHasOleBeforeTheTestRuns() throws Exception {
        PersonWindow.toolkit(); // a first test starts JavaFX itself: the extension does its part right after
        WindowsFxThread.ole();
        assertTrue(WindowsFxThread.done(), "initialized once JavaFX is up");
        // Asked again on the same thread, OLE answers S_FALSE: it was initialized there already.
        assertEquals(1, FxWait.fx(() -> WindowsFxThread.Ole32.LIB.OleInitialize(com.sun.jna.Pointer.NULL)));
        FxWait.onFx(WindowsFxThread.Ole32.LIB::OleUninitialize); // the count that second call added, taken back
    }
}

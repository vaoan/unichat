package app.unichat.ui.settings;

import app.unichat.OverTheWire;
import app.unichat.Present;
import app.unichat.api.WindowRoles;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowSide;
import app.unichat.service.WindowViews;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Ajustes closed once its core is gone (a window alone whose link closed, a test's links closed before its windows)
 * closes all the same and lets go of itself, so the next one opens anew: the full run over the wire once left one open for every later test.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsWindowCoreGoneUiTest {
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
    @SuppressWarnings("NullAway") // the harness's end reads nothing of JUnit's context
    void aSettingsWindowWhoseCoreWentClosesAndTheNextOpensAnew() throws Exception {
        MockChatService svc = new MockChatService();
        try {
            OverTheWire.on();
            WindowRoles roles = WindowSide.roles(svc, "settings-core-gone");
            Stage owner = FxWait.fx(Stage::new);
            FxWait.onFx(() -> SettingsWindow.show(owner, roles, id -> { }));
            Stage first = Present.of(FxWait.fx(SettingsWindow::current));
            new OverTheWire().afterEach(null); // the core's links close, the window still open
            FxWait.onFx(first::close);
            assertNull(FxWait.fx(SettingsWindow::current), "closed, whatever the core: the next show opens anew");
            assertNull(FxWait.fx(SettingsWindow::signInPage), "nothing of it kept");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }
}

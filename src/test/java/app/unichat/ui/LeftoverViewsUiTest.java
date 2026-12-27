package app.unichat.ui;

import app.unichat.service.ToldService;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window a test closed without letting its view go: the view is let go after the test, once. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LeftoverViewsUiTest {
    @Test
    void aClosedWindowsViewIsLetGoOnce() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        ToldService svc = new ToldService();
        var _ = app.unichat.autosave.AutoSave.of(svc); // the service's own, as its session starts it: not the view's
        var _ = app.unichat.service.WindowViews.ofItsOwn(svc).composing().picking(); // the session's, as its first window starts them
        int before = svc.listening();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new MainView(svc, s, () -> { }, url -> { }), 900, 600));
            s.show();
            return s;
        });
        FxWait.settled();
        assertTrue(svc.listening() > before, "the view listens to the core");
        FxWait.onFx(() -> {
            stage.close(); // as tests did, leaving the view
            LeftoverViews.disposeView(stage);
        });
        assertEquals(before, svc.listening(), () -> "let go, it no longer listens: " + svc.listeners());
        FxWait.onFx(() -> LeftoverViews.disposeView(stage)); // again: nothing more to let go, nothing thrown
        assertEquals(before, svc.listening());
        svc.stop();
    }
}

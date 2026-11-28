package app.unichat.ui;

import app.unichat.service.MockChatService;
import app.unichat.support.Storage;
import app.unichat.ui.desktop.Notifier;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

/** The watchdog stopped the local server before the disk filled: the top bar says so, and how much room it needs. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class DiskBannerUiTest {
    @Test
    void theTopBarSaysTheServerStoppedForTheDisk() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        MockChatService svc = new MockChatService();
        Stage[] stage = new Stage[1];
        MainView view = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            MainView v = new MainView(svc, stage[0], new Notifier(() -> { }, () -> { }, id -> { }, () -> { }), () -> { }, u -> { });
            stage[0].setScene(new Scene(v, 1000, 700));
            stage[0].show();
            return v;
        });
        try {
            FxWait.settled();
            String expected = Storage.serverStoppedText(Storage.SHARED.free());
            Storage.SHARED.serverStopped(true);
            FxWait.until("the top bar says the server stopped for the disk",
                    () -> view.lookupAll(".connection-banner").stream().anyMatch(n -> expected.equals(((Label) n).getText())));
            Storage.SHARED.serverStopped(false);
            FxWait.until("and stops saying it once it's started again",
                    () -> view.lookupAll(".connection-banner").stream().noneMatch(n -> expected.equals(((Label) n).getText())));
        } finally {
            Storage.SHARED.serverStopped(false);
            FxWait.onFx(() -> {
                view.dispose();
                stage[0].close();
            });
            svc.stop();
        }
    }
}

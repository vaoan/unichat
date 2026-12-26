package app.unichat.ui;

import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rail keeps its order now that the core says what it shows: the inbox and folders on top, the networks, then the
 * archive below them (dimmed), adding an account and the gear (the rail as it was before the core drew it).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RailOrderUiTest {
    @Test
    void theArchiveSitsBelowTheNetworks() throws Exception {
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
            MainView v = new MainView(svc, stage[0], () -> { }, u -> { });
            stage[0].setScene(new Scene(v, 1000, 700));
            stage[0].show();
            return v;
        });
        try {
            FxWait.settled();
            List<Node> rail = FxWait.fx(() -> List.copyOf(((javafx.scene.Parent) app.unichat.Present.of(view.lookup(".rail"))).getChildrenUnmodifiable()));
            int networks = indexOf(rail, "rail-scroll");
            int archive = indexOf(rail, "rail-archive");
            int add = indexOf(rail, "rail-add");
            assertTrue(networks >= 0 && archive > networks && add > archive, "networks, then the archive, then add: " + rail);
        } finally {
            FxWait.onFx(() -> {
                view.dispose();
                stage[0].close();
            });
            svc.stop();
        }
    }

    private static int indexOf(List<Node> nodes, String styleClass) {
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).getStyleClass().contains(styleClass)) return i;
        return -1;
    }
}

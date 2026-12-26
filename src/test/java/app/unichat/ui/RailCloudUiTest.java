package app.unichat.ui;

import app.unichat.api.CloudSync;

import app.unichat.Present;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowViews;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Files going up show on the settings gear, a ring over it: the rail and the chat never move; a click goes to the detail. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RailCloudUiTest {
    @Test
    void theRingIsDrawnOverTheGearAndItsClickGoesToTheDetail() throws Exception {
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
        FxWait.settled();
        FakeCloud cloud = new FakeCloud();
        WindowViews.of(svc).useSession(new FakeSession(cloud)); // the core's cloud: the gear's round is the core's
        FxWait.settled();
        Button gear = FxWait.fx(() -> view.lookupAll(".rail-button").stream().map(n -> (Button) n)
                .filter(b -> "Ajustes".equals(b.getAccessibleText())).findFirst().orElseThrow());
        Node ring = FxWait.fx(() -> view.lookup(".rail-cloud-ring"));
        Node timeline = FxWait.fx(() -> view.lookup(".chat-list"));
        Bounds gearBefore = FxWait.fx(() -> gear.localToScene(gear.getBoundsInLocal()));
        Bounds listBefore = FxWait.fx(() -> timeline.localToScene(timeline.getBoundsInLocal()));
        assertFalse(FxWait.fx(ring::isVisible), "nothing going up: no ring");

        CloudSync.Status up = new CloudSync.Status(true, Instant.now(), null, 0, 9,
                new CloudSync.Activity(CloudSync.Step.UPLOADING, 2, 12, "foto.jpg", 450, 1000, 2_400_000), 0, null, 0, null);
        cloud.status(up);
        FxWait.until("the core's round shows on the gear", ring::isVisible);
        assertEquals(gearBefore, FxWait.fx(() -> gear.localToScene(gear.getBoundsInLocal())), "the gear didn't move nor grow");
        assertEquals(listBefore, FxWait.fx(() -> timeline.localToScene(timeline.getBoundsInLocal())), "nor did anything beside it");
        assertTrue(FxWait.fx(() -> gear.getTooltip().getText()).startsWith("Nube: subiendo 3 de 12"), "hovering says what it's doing");

        FxWait.onFx(gear::fire);
        FxWait.until("Ajustes opens on Nube", () -> "cloud".equals(SettingsWindow.currentPage()));
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        FxWait.settled();
        cloud.status(new CloudSync.Status(true, Instant.now(), null, 12, 0));
        FxWait.until("done: the ring goes", () -> !ring.isVisible());
        assertEquals("Ajustes", FxWait.fx(() -> gear.getTooltip().getText()));
        FxWait.onFx(stage[0]::close);
        svc.stop();
    }
}

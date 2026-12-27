package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.BridgeReleases;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Core;
import app.unichat.service.FakeBridgeReleases;
import app.unichat.service.MockChatService;
import app.unichat.ui.settings.SettingsWindow;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A bridge with a newer release out puts a "!" on the Java window's gear, said to a screen reader; a click goes to the list. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RailBridgeUiTest {
    private static final Outdated WA = new Outdated("whatsapp", "v0.2612.0", "v0.2701.0",
            "https://github.com/mautrix/whatsapp/releases/tag/v0.2701.0");

    private static List<String> marks(Button b) {
        return b.getGraphic().lookupAll(".rail-badge").stream().filter(Node::isVisible).map(n -> ((Label) n).getText()).toList();
    }

    @Test
    void theMarkComesAndGoesWithTheCoreAndLeadsToTheList() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        BridgeReleases before = Core.bridgeReleases();
        FakeBridgeReleases releases = new FakeBridgeReleases();
        Core.use(releases);
        MockChatService svc = new MockChatService();
        Stage[] stage = new Stage[1];
        try {
            MainView view = FxWait.fx(() -> {
                stage[0] = new Stage();
                stage[0].setOpacity(0);
                MainView v = new MainView(svc, stage[0], () -> { }, u -> { });
                stage[0].setScene(new Scene(v, 1000, 700));
                stage[0].show();
                return v;
            });
            FxWait.settled();
            Button gear = FxWait.fx(() -> view.lookupAll(".rail-button").stream().map(n -> (Button) n)
                    .filter(b -> "Ajustes".equals(b.getAccessibleText())).findFirst().orElseThrow());
            assertEquals(List.of(), FxWait.fx(() -> marks(gear)), "up to date: no mark");

            releases.set(List.of(WA));
            FxWait.until("the core's mark shows on the gear", () -> marks(gear).equals(List.of("!")));
            String said = "Ajustes. Hay una versión nueva del puente de WhatsApp (Ajustes → Redes)";
            assertEquals(said, FxWait.fx(gear::getAccessibleText), "a screen reader hears which bridge");
            assertEquals("Hay una versión nueva del puente de WhatsApp (Ajustes → Redes)", FxWait.fx(() -> gear.getTooltip().getText()));

            FxWait.onFx(gear::fire);
            FxWait.until("Ajustes opens on Redes", () -> "networks".equals(SettingsWindow.currentPage()));
            FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
            FxWait.settled();

            releases.set(List.of());
            FxWait.until("up to date again: the mark goes", () -> marks(gear).isEmpty());
            assertEquals("Ajustes", FxWait.fx(gear::getAccessibleText));
        } finally {
            if (stage[0] != null) FxWait.onFx(stage[0]::close);
            svc.stop();
            Core.use(before);
        }
    }
}

package app.unichat.ui;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ListedService;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A window nobody touches while a busy account syncs: the session's changes redraw the open chat's header, and the list
 * only when it reads otherwise (it hears its own role). It was drawn again, asked of the core whole, at every change.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class IdleWindowUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        TimelineWindow.toolkit();
    }

    @Test
    void changesThatChangeNothingShownDrawTheListNoMore() throws Exception {
        ListedService svc = new ListedService();
        Chat ana = ListedService.chat("!ana:test", Network.TELEGRAM, "Ana", Instant.parse("2026-12-01T10:00:00Z"));
        svc.put(ana, ListedService.chat("!beto:test", Network.WHATSAPP, "Beto", Instant.parse("2026-12-01T09:00:00Z")));
        Stage stage = FxWait.fx(Stage::new);
        MainView view = FxWait.fx(() -> {
            stage.setOpacity(0);
            MainView v = new MainView(svc, stage, () -> { }, url -> { });
            stage.setScene(new Scene(v, 1000, 600));
            stage.show();
            return v;
        });
        try {
            FxWait.until("the list shows", () -> !stage.getScene().getRoot().lookupAll(".chat-list .list-cell").isEmpty());
            FxWait.onFx(() -> view.openChatId(ana.id()));
            FxWait.settled();
            int drawn = FxWait.fx(() -> view.list().draws());
            for (int i = 0; i < 10; i++) svc.told(); // a sync each: someone typing in a server, a receipt
            FxWait.settled();
            assertEquals(drawn, (int) FxWait.fx(() -> view.list().draws()), "the header was drawn again, the list never");
            ana.setLastPreview("¿vienes?");
            svc.told();
            FxWait.until("a row that reads otherwise is drawn", () -> view.list().draws() > drawn);
        } finally {
            svc.stop();
            FxWait.onFx(() -> {
                view.dispose();
                stage.close();
                stage.getScene().setRoot(new javafx.scene.layout.Pane());
            });
        }
    }
}

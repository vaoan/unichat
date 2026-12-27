package app.unichat.ui.timeline;

import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

/** An item of a message's menu the core no longer does (the message changed while the menu was open) is said, not lost. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MenuActFailureUiTest {
    private static final String CHAT = "!family:demo";
    private final MockChatService svc = new MockChatService();
    @SuppressWarnings("NullAway.Init") // the test sets it on the FX thread
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // the test sets it on the FX thread
    private MainView view;

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        svc.stop();
        FxWait.onFx(() -> { // the view goes with its window: disposed and out of its scene (src/test/CLAUDE.md)
            view.dispose();
            stage.close();
            stage.getScene().setRoot(new javafx.scene.layout.Pane());
        });
    }

    @Test
    void anItemNoLongerOfferedIsSaid() throws Exception {
        svc.noAutoReplies();
        Message m = svc.messages(CHAT).stream().filter(x -> !x.isMedia() && !x.deleted()).reduce((a, b) -> b).orElseThrow();
        FxWait.onFx(() -> {
            stage = new Stage();
            stage.setOpacity(0);
            view = new MainView(svc, stage, () -> { }, url -> { });
            stage.setScene(new Scene(view, 900, 700));
            stage.show();
            view.openChatId(CHAT);
        });
        MenuItem pin = FxWait.fx(() -> view.thread().actions().messageMenu(m).getItems().stream()
                .filter(i -> I18n.t("message.pin").equals(i.getText())).findFirst().orElseThrow());
        m.setDeleted(true); // deleted while its menu was open: nothing of it is pinned now
        FxWait.onFx(pin::fire);
        FxWait.until("the core's reason is said", () -> FxWait.fx(() -> {
            Label toast = (Label) view.lookup(".toast");
            return toast.isVisible() && I18n.t("menu.gone").equals(toast.getText());
        }));
    }
}

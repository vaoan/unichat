package app.unichat.ui;

import app.unichat.OverTheWire;
import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.desktop.Notifier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A window in another process holds copies of the core's chats: what it shows of a chat follows the core, asked again
 * after each change, never the copy it was given. Here the window speaks to the core through the protocol.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowFollowsTheCoreUiTest {
    private @Nullable Stage stage;

    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started it
        }
    }

    @AfterEach
    void close() throws InterruptedException {
        FxWait.onFx(() -> {
            Stage s = stage;
            if (s != null) s.close();
        });
    }

    @Test
    void theHeadersStarTurnsAChatIntoAFavoriteAndBackAsTheCoreHasIt() throws InterruptedException {
        OverTheWire.on();
        MockChatService svc = new MockChatService();
        String id = "!family:demo";
        assertFalse(Present.of(svc.chat(id)).favorite(), "a chat that isn't a favorite yet");
        MainView view = FxWait.fx(() -> {
            Stage s = new Stage();
            stage = s;
            MainView v = new MainView(svc, s, new Notifier(() -> { }, () -> { }, x -> { }, () -> { }), () -> { }, url -> { });
            s.setScene(new Scene(v, 1100, 760));
            s.show();
            v.openChatId(id);
            return v;
        });
        FxWait.until("the chat open", () -> id.equals(view.currentChatId()));
        FxWait.onFx(() -> star(view).fire());
        FxWait.until("a favorite in the core", () -> Present.of(svc.chat(id)).favorite());
        FxWait.until("and on its star", () -> star(view).getStyleClass().contains("active"));
        FxWait.onFx(() -> star(view).fire());
        FxWait.until("not a favorite any more, in the core", () -> !Present.of(svc.chat(id)).favorite());
        FxWait.until("nor on its star", () -> !star(view).getStyleClass().contains("active"));
    }

    private static Button star(MainView view) {
        String text = I18n.t("thread.favorite");
        for (Node n : view.lookupAll(".button")) {
            if (n instanceof Button b && text.equals(b.getAccessibleText())) return b;
        }
        throw new IllegalStateException("no star in the header");
    }
}

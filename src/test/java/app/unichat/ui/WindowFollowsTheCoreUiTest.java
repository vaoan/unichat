package app.unichat.ui;

import app.unichat.OverTheWire;
import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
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
            MainView v = new MainView(svc, s, () -> { }, url -> { });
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

    /** The header's archive button is the core's action of the chat's panel, done as its menu's item. */
    @Test
    void theHeadersArchiveButtonArchivesAsTheCoreDoes() throws Exception {
        OverTheWire.on();
        MockChatService svc = new MockChatService();
        String id = "!family:demo";
        assertFalse(Present.of(svc.chat(id)).archived(), "a chat that isn't archived yet");
        MainView view = FxWait.fx(() -> {
            Stage s = new Stage();
            stage = s;
            MainView v = new MainView(svc, s, () -> { }, url -> { });
            s.setScene(new Scene(v, 1100, 760));
            s.show();
            v.openChatId(id);
            return v;
        });
        FxWait.until("the chat open", () -> id.equals(view.currentChatId()));
        FxWait.onFx(() -> button(view, I18n.t("thread.archive", Shortcuts.keysOf(app.unichat.api.KeyAction.ARCHIVE))).fire());
        FxWait.until("archived in the core", () -> Present.of(svc.chat(id)).archived());
        svc.setArchived(id, false).get(); // the demo's data is the whole run's
    }

    private static Button star(MainView view) {
        return button(view, I18n.t("thread.favorite"));
    }

    private static Button button(MainView view, String text) {
        for (Node n : view.lookupAll(".button")) {
            if (n instanceof Button b && text.equals(b.getAccessibleText())) return b;
        }
        throw new IllegalStateException("no " + text + " in the header");
    }

}

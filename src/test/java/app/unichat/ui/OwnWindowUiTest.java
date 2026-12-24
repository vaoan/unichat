package app.unichat.ui;

import app.unichat.api.WindowState;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A window a test builds on its own keeps its place and drafts to itself: no other test's reach it, and its reach none. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class OwnWindowUiTest {
    private static final String CHAT = "!family:demo";

    private final WindowState other = WindowStates.shared().of("another-test");

    @AfterEach
    void forget() throws Exception {
        other.setDraft(CHAT, "");
        WindowStates.shared().flush();
    }

    @Test
    void anotherTestsDraftNeverReachesIt() throws Exception {
        other.setDraft(CHAT, "left by another test");
        MockChatService svc = new MockChatService();
        TimelineWindow.toolkit();
        Stage stage = FxWait.fx(Stage::new);
        MainView view = FxWait.fx(() -> new MainView(svc, stage, () -> { }, url -> { }));
        try {
            FxWait.onFx(() -> {
                stage.setOpacity(0);
                stage.setScene(new Scene(view, 1000, TimelineWindow.HEIGHT));
                stage.show();
                view.openChatId(CHAT);
            });
            FxWait.settled();
            TextArea box = FxWait.fx(() -> (TextArea) view.lookup(".composer-input"));
            assertEquals("", FxWait.fx(box::getText), "the shared file's draft isn't this window's");
            FxWait.onFx(() -> box.setText("mine"));
            FxWait.settled();
        } finally {
            FxWait.onFx(() -> {
                view.dispose();
                stage.close();
                stage.getScene().setRoot(new javafx.scene.layout.Pane());
            });
            svc.stop();
        }
        assertEquals("left by another test", other.draft(CHAT), "this window's draft stayed its own");
    }
}

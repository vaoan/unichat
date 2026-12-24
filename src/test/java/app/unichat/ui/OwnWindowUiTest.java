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
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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

    @Test
    void itsUploadsNeverReachTheSharedFile(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("own-window-" + java.util.UUID.randomUUID() + ".txt"), "x");
        Path shared = app.unichat.service.UploadQueue.keptFile(true);
        MockChatService svc = new MockChatService();
        TimelineWindow.toolkit();
        Stage stage = FxWait.fx(Stage::new);
        MainView view = FxWait.fx(() -> new MainView(svc, stage, () -> { }, url -> { }));
        try {
            app.unichat.service.UploadQueue.of(app.unichat.service.WindowSide.of(svc))
                    .addAll(List.of(new app.unichat.service.UploadQueue.Upload(CHAT, file, null, app.unichat.service.SendAs.AS_IS)));
            assertFalse(Files.exists(shared) && Files.readString(shared).contains(file.getFileName().toString()),
                    "a test window's batch is its own: no later test's window takes it up");
        } finally {
            FxWait.onFx(() -> {
                view.dispose();
                stage.close();
            });
            app.unichat.service.UploadQueue.forget(app.unichat.service.WindowSide.of(svc));
            svc.stop();
        }
    }
}

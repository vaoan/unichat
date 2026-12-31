package app.unichat.ui.media;

import app.unichat.service.MediaSource;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A disposed player's file is released on Windows with no collection of the test's own: JavaFX left its reader to be
 * collected, and Windows held the file open till then (CI: every one, three seconds on and more).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
@EnabledOnOs(OS.WINDOWS)
class DisposedFilesUiTest {
    @TempDir Path dir;

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void letGo() throws Exception {
        OwnPlayers.letGo(dir);
    }

    /** Three clips played and let go together (a scroll past them): each file can be deleted then. */
    @GoodClipsPlay
    void theFilesOfPlayersLetGoAreReleased() throws Exception {
        StackPane root = FxWait.fx(StackPane::new);
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(root, 640, 240));
            s.show();
            return s;
        });
        List<Path> folders = new ArrayList<>();
        List<InlineVideo> videos = new ArrayList<>();
        try {
            for (int i = 0; i < 3; i++) {
                Path folder = Files.createDirectory(dir.resolve("clip" + i));
                Path clip = TestClips.mp4(folder.resolve("clip.mp4"), 160, 120, 50);
                MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(clip);
                String url = "mxc://s/" + i;
                folders.add(folder);
                videos.add(FxWait.fx(() -> {
                    InlineVideo v = new InlineVideo(source, url, 160, 120, StackPane::new);
                    root.getChildren().add(v);
                    return v;
                }));
            }
            for (InlineVideo v : videos) {
                FxWait.until("plays", () -> {
                    MediaPlayer p = v.player();
                    return p != null && p.getStatus() == MediaPlayer.Status.PLAYING;
                });
            }
            FxWait.onFx(() -> root.getChildren().clear());
            for (Path folder : folders) {
                FxWait.until("every player of " + folder.getFileName() + " disposed", () -> MediaPlayers.holding(folder) == 0);
                FxWait.until(folder.getFileName() + "'s file released", () -> OwnPlayers.released(folder));
            }
        } finally {
            FxWait.onFx(stage::close);
        }
    }
}

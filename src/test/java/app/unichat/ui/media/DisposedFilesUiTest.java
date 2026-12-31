package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.media.MediaPlayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * A disposed player's file is released on Windows with no collection of the test's own: JavaFX left its reader to be
 * collected, and Windows held the file open till then (CI: 40 of 40, three seconds on and more). Players with no
 * picture on screen, as a voice note's: drawing a video's frames made collections of their own, which hid it.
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

    /**
     * Clips played and let go one after another, each a copy of one made first (as CI's diagnosis did, where every
     * file stayed open three seconds and more): each file can be deleted then.
     */
    @TestTemplate
    @GoodClipsPlay
    void theFilesOfPlayersLetGoAreReleased() throws Exception {
        Path made = TestClips.mp4(Files.createDirectory(dir.resolve("made")).resolve("clip.mp4"), 160, 120, 50);
        for (int i = 0; i < 3; i++) {
            Path folder = Files.createDirectory(dir.resolve("clip" + i));
            Path clip = Files.copy(made, folder.resolve("clip.mp4"));
            MediaPlayer p = Present.of(FxWait.fx(() -> {
                MediaPlayer m = MediaPlayers.open(clip, why -> { });
                if (m != null) {
                    m.setMute(true);
                    MediaPlayers.play(m);
                }
                return m;
            }));
            FxWait.until("plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
            FxWait.onFx(() -> MediaPlayers.letGo(p));
            FxWait.until("its player disposed", () -> MediaPlayers.holding(folder) == 0);
            FxWait.until(folder.getFileName() + "'s file released", () -> OwnPlayers.released(folder));
        }
    }
}

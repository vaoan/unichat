package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.media.MediaPlayer;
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
     * What the test made before its players is collected: making the clips left a heap about to be collected, and that
     * collection, by chance, closed what the players held (CI: the test passed without {@link FileRelease}).
     */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "DM_GC", justification = "before any player is made: it can't close their files, only keep chance from doing it (as its NOPMD says)")
    private static void startClean() {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, before the players: chance collections would close their files
    }

    /** Three clips played and let go together: each file can be deleted then. */
    @GoodClipsPlay
    void theFilesOfPlayersLetGoAreReleased() throws Exception {
        List<Path> folders = new ArrayList<>();
        List<Path> clips = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Path folder = Files.createDirectory(dir.resolve("clip" + i));
            folders.add(folder);
            clips.add(TestClips.mp4(folder.resolve("clip.mp4"), 160, 120, 50));
        }
        startClean();
        List<MediaPlayer> players = new ArrayList<>();
        for (Path clip : clips) {
            players.add(Present.of(FxWait.fx(() -> {
                MediaPlayer p = MediaPlayers.open(clip, why -> { });
                if (p != null) {
                    p.setMute(true);
                    MediaPlayers.play(p);
                }
                return p;
            })));
        }
        for (MediaPlayer p : players) FxWait.until("plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
        FxWait.onFx(() -> players.forEach(MediaPlayers::letGo));
        for (Path folder : folders) {
            FxWait.until("every player of " + folder.getFileName() + " disposed", () -> MediaPlayers.holding(folder) == 0);
            FxWait.until(folder.getFileName() + "'s file released", () -> OwnPlayers.released(folder));
        }
    }
}

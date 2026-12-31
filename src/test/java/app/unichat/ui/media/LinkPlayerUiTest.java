package app.unichat.ui.media;

import app.unichat.model.Chat;
import app.unichat.model.LinkMedia;
import app.unichat.model.Message;
import app.unichat.service.MediaSource;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.FileNotFoundException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A link's player is the core's message, asked off the UI thread while its row is drawn (asking it there waited on the
 * core): a video of a known size keeps its place meanwhile, so the row doesn't grow and move the chat when it comes;
 * the player fills it once it comes, and one the core didn't give leaves no place kept.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LinkPlayerUiTest {
    private @Nullable Stage stage;

    @BeforeAll
    static void toolkit() throws InterruptedException {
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
    void close() throws InterruptedException {
        Stage s = stage;
        if (s != null) FxWait.onFx(s::close);
    }

    /** A core whose link message comes once let go: the real one, or a failure when {@code fails}. */
    private static MediaSource core(CountDownLatch letGo, boolean fails) {
        return new MediaSource() {
            @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
                return CompletableFuture.failedFuture(new FileNotFoundException("not in this test"));
            }

            @Override public Message linkMessage(LinkMedia lm, String chatId, int width, int height, boolean gif) {
                try {
                    letGo.await(); // let go by the test; JUnit's timeout is the limit (src/test/CLAUDE.md)
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (fails) throw new IllegalStateException("the core didn't answer in time");
                return MediaSource.super.linkMessage(lm, chatId, width, height, gif);
            }
        };
    }

    private VBox shown(MediaSource source, LinkMedia lm, int width, int height) throws InterruptedException {
        return FxWait.fx(() -> {
            StackPane root = new StackPane();
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 480, 360));
            s.show();
            stage = s;
            MessageMedia media = new MessageMedia(source, app.unichat.ui.NoTimeline.of(), u -> { }, t -> { }, s::getScene,
                    new AudioPlayback(source, t -> { }));
            Node slot = media.linkPlayer(lm, width, height, false, new Chat("!c"));
            root.getChildren().add(slot);
            return (VBox) slot;
        });
    }

    @Test
    void aVideoKeepsItsPlaceUntilTheCoreGivesItAndNoneIsKeptWhenItDoesnt() throws InterruptedException {
        CountDownLatch letGo = new CountDownLatch(1);
        VBox slot;
        try {
            slot = shown(core(letGo, true), new LinkMedia(LinkMedia.Kind.VIDEO, "https://example.org/v.mp4", "video/mp4", 1000), 640, 360);
            MediaSizes.Size size = MediaSizes.media(640, 360);
            assertEquals(size.width(), FxWait.fx(slot::getMinWidth), "its place kept, as wide as it will be");
            assertEquals(size.height(), FxWait.fx(slot::getMinHeight), "and as tall");
            assertTrue(FxWait.fx(() -> slot.getChildren().isEmpty()), "nothing drawn yet");
        } finally {
            letGo.countDown();
        }
        FxWait.settled();
        assertEquals(Region.USE_COMPUTED_SIZE, FxWait.fx(slot::getMinHeight), "not given: no place kept");
        assertTrue(FxWait.fx(() -> slot.getChildren().isEmpty()));
    }

    @Test
    void theCoresPlayerFillsItsPlaceWhenItComes() throws InterruptedException {
        CountDownLatch letGo = new CountDownLatch(1);
        VBox slot;
        try {
            slot = shown(core(letGo, false), new LinkMedia(LinkMedia.Kind.AUDIO, "https://example.org/a.mp3", "audio/mpeg", 1000), 0, 0);
            assertEquals(Region.USE_COMPUTED_SIZE, FxWait.fx(slot::getMinHeight), "a sound has no size to keep");
            assertTrue(FxWait.fx(() -> slot.getChildren().isEmpty()));
        } finally {
            letGo.countDown();
        }
        FxWait.settled();
        assertFalse(FxWait.fx(() -> slot.getChildren().isEmpty()), "its player drawn");
    }
}

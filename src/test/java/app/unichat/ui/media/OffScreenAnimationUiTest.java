package app.unichat.ui.media;

import app.unichat.TestPictures;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Only the animations that can be seen hold their frames: a sticker set of 50 big GIFs kept every tile's frames, moving
 * or not (past the budget, scrolled away), and ran a 1 GB heap out. Scrolled away they let go and keep the picture they
 * show; scrolled back they read their frames again from the file.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class OffScreenAnimationUiTest {
    private static final int COUNT = 30;
    private static final int SIDE = 64;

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

    /**
     * A sticker grid built away from the screen, or a row dropped before its window showed it: its animation was never
     * seen, so it never "went out of sight", and its frames stayed for good (258 MB of 49 such stickers after 11 minutes).
     */
    @Test
    void oneNeverShownLetsGoOfItsFramesAndReadsThemWhenShown() throws Exception {
        AnimatedImage.Frames frames = AnimatedImage.decode(TestPictures.gif(dir.resolve("never.gif"), SIDE, SIDE, 4), SIDE, SIDE);
        ImageView view = FxWait.fx(ImageView::new);
        FxWait.onFx(() -> AnimatedImage.play(view, frames));
        FxWait.until("never shown: its frames let go", () -> !AnimatedImage.holdsFrames(view));
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new VBox(view), SIDE * 2, SIDE * 2));
            s.show();
            return s;
        });
        FxWait.until("shown at last: read again and moving", () -> AnimatedImage.moving(view));
        FxWait.onFx(stage::close);
    }

    @Test
    void scrolledAwayTheyLetGoOfTheirFramesAndReadThemAgainWhenBack() throws Exception {
        List<AnimatedImage.Frames> decoded = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            decoded.add(AnimatedImage.decode(TestPictures.gif(dir.resolve("s" + i + ".gif"), SIDE, SIDE, 4), SIDE, SIDE));
        }
        List<ImageView> views = new ArrayList<>();
        Stage stage = FxWait.fx(() -> {
            VBox column = new VBox(4);
            for (AnimatedImage.Frames _ : decoded) {
                ImageView v = new ImageView();
                views.add(v);
                column.getChildren().add(v);
            }
            ScrollPane scroll = new ScrollPane(column);
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(scroll, 200, 300));
            s.show();
            for (int i = 0; i < COUNT; i++) AnimatedImage.play(views.get(i), decoded.get(i));
            return s;
        });
        try {
            ImageView first = views.get(0);
            ImageView last = views.get(COUNT - 1);
            FxWait.until("the first ones move", () -> AnimatedImage.moving(first));
            FxWait.settled();
            assertFalse(FxWait.fx(() -> AnimatedImage.holdsFrames(last)), "out of view: no frames held");
            assertTrue(FxWait.fx(() -> last.getImage() != null), "but its picture still shows when scrolled to");

            FxWait.onFx(() -> ((ScrollPane) stage.getScene().getRoot()).setVvalue(1));
            FxWait.until("the last one moves, read again from its file", () -> AnimatedImage.moving(last));
            FxWait.until("the first one let go", () -> !AnimatedImage.holdsFrames(first));
            assertTrue(FxWait.fx(() -> first.getImage() != null), "keeping the picture it showed");
            long moving = FxWait.fx(() -> views.stream().filter(AnimatedImage::moving).count());
            assertTrue(moving < COUNT / 2, "only what's in view moves: " + moving);
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    @Test
    void oneThatCantPlayIsNotReadAgainEachTimeItsLookedAt() throws Exception {
        // Past the budget, every look (a scroll step, a sheet closing, the window back after waking) read its frames
        // again from the file and threw them away: a heap full of garbage, the sync thread out of memory (2026-11-13).
        List<AnimatedImage.Frames> decoded = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            decoded.add(AnimatedImage.decode(TestPictures.gif(dir.resolve("b" + i + ".gif"), SIDE, SIDE, 4), SIDE, SIDE));
        }
        long full = 1L << 40;
        assertTrue(AnimationBudget.SHARED.take(full), "the budget taken by what already plays");
        List<ImageView> views = new ArrayList<>();
        Stage stage = FxWait.fx(() -> {
            VBox column = new VBox(4);
            for (var _ : decoded) {
                ImageView v = new ImageView();
                views.add(v);
                column.getChildren().add(v);
            }
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(column, 200, 500));
            s.show();
            for (int i = 0; i < decoded.size(); i++) AnimatedImage.play(views.get(i), decoded.get(i));
            return s;
        });
        try {
            FxWait.settled();
            int before = AnimatedImage.RELOADS.get();
            for (int i = 0; i < 5; i++) {
                VBox sheet = new VBox();
                FxWait.onFx(() -> AnimatedImage.cover(stage.getScene(), sheet));
                FxWait.settled();
                FxWait.onFx(() -> AnimatedImage.cover(stage.getScene(), null));
                FxWait.settled();
            }
            assertEquals(0, AnimatedImage.RELOADS.get() - before, "no room: nothing read again");
            assertFalse(FxWait.fx(() -> views.stream().anyMatch(AnimatedImage::moving)), "and none moves");
            assertTrue(FxWait.fx(() -> views.stream().allMatch(v -> v.getImage() != null)), "each shows its picture");
        } finally {
            AnimationBudget.SHARED.release(full);
            FxWait.onFx(stage::close);
        }
    }
}

package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import app.unichat.ui.Waits;
import javafx.scene.Node;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A picture's "try again" and a panel's tile, pressed with the pointer as a person does. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MediaLoadingPressUiTest {
    private final HBox root = new HBox(20);
    private @Nullable PersonStage stage;

    @BeforeEach
    void open() throws Exception {
        stage = PersonStage.show(root, 500, 300);
    }

    @AfterEach
    void close() throws Exception {
        Present.of(stage).close();
    }

    private Person person() {
        return Present.of(stage).person;
    }

    @Test
    @Covers({"media/MediaLoading.java:offerRetry.media.retry", "media/MediaLoading.java:offerRetry.retry.addEventHandler"})
    void tryAgainLoadsItAgainAndNeverReachesTheBox() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        AtomicInteger boxClicks = new AtomicInteger();
        StackPane box = FxWait.fx(() -> {
            StackPane b = new StackPane();
            b.setPrefSize(120, 120);
            b.setOnMouseClicked(e -> boxClicks.incrementAndGet()); // what sends a sticker or opens a photo
            root.getChildren().add(b);
            MediaLoading.track(b, progress -> {
                loads.incrementAndGet();
                return CompletableFuture.failedFuture(new java.io.IOException("not downloaded"));
            });
            return b;
        });
        // Laid out first: just added, it has no size yet, and the pointer sent to its middle lands on the box's corner.
        FxWait.until("try again shows", () -> {
            @Nullable Node shown = box.lookup(".media-retry");
            return shown != null && shown.getLayoutBounds().getWidth() > 0;
        });
        FxWait.settled();
        Node retry = FxWait.fx(() -> box.lookup(".media-retry"));
        List<String> heard = Waits.mouseHeard();
        assertEquals(I18n.t("media.retry"), FxWait.fx(retry::getAccessibleText));
        Person.reachable(retry);
        person().press(retry);
        Waits.until("loaded again, and failed again: try again is back", () -> loads.get() == 2 && box.lookup(".media-retry") != null,
                () -> loads.get() + " loads, the box holds " + box.getChildren() + ", heard " + heard);
        assertEquals(0, boxClicks.get(), "the press was the button's, never the box's");
    }

    @Test
    @Covers("media/MediaTile.java:of.tile.setOnMouseClicked")
    void aTilePressedWithThePointerDoesItsThingAndTheOtherButtonDoesNot() throws Exception {
        AtomicInteger acts = new AtomicInteger();
        StackPane tile = FxWait.fx(() -> {
            StackPane t = MediaTile.of(new ImageView(), 80, 80, "sticker-tile", "Un sticker", true, acts::incrementAndGet);
            root.getChildren().add(t);
            return t;
        });
        FxWait.settled();
        Person.reachable(tile);
        person().press(tile);
        assertEquals(1, acts.get(), "a press sends it");
        person().rightPress(tile);
        assertEquals(1, acts.get(), "the other button is for its menu, not to send");
        assertNull(FxWait.<javafx.stage.@Nullable PopupWindow, RuntimeException>fx(() -> Person.popupOf(tile)), "a tile has no menu of its own");
    }
}

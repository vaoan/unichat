package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The photo viewer as a person uses it: its buttons pressed with the pointer, the picture clicked and dragged, its keys typed. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MediaViewerPressUiTest {
    @TempDir
    Path dir;
    private @Nullable PersonStage owner;
    private final AtomicInteger saves = new AtomicInteger();

    @BeforeEach
    void open() throws Exception {
        owner = PersonStage.show(new StackPane(), 1000, 800);
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(owner).close();
        } finally {
            FxWait.onFx(() -> {
                for (Window w : List.copyOf(Window.getWindows())) if (isViewer(w)) w.hide();
            });
        }
    }

    private Person person() {
        return Present.of(owner).person;
    }

    /** The viewer over {@code count} pictures, open on {@code start}, its picture drawn and the keyboard on it. */
    private Stage viewer(int count, int start) throws java.io.IOException, InterruptedException {
        List<MediaViewer.Item> items = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            Path f = dir.resolve("foto" + i + ".png");
            ImageIO.write(new BufferedImage(1600, 1200, BufferedImage.TYPE_INT_RGB), "png", f.toFile());
            items.add(new MediaViewer.Item("foto" + i, () -> CompletableFuture.completedFuture(f), saves::incrementAndGet));
        }
        FxWait.onFx(() -> MediaViewer.show(Present.of(owner).stage, items, start));
        FxWait.until("the picture shows", () -> shown() != null && photo().view().getImage() != null && photo().getWidth() > 0);
        FxWait.settled();
        return Present.of(FxWait.fx(MediaViewerPressUiTest::shown));
    }

    private static boolean isViewer(Window w) {
        return w.isShowing() && w.getScene() != null && w.getScene().getRoot().getStyleClass().contains("media-viewer");
    }

    private static @Nullable Stage shown() {
        return (Stage) Window.getWindows().stream().filter(MediaViewerPressUiTest::isViewer).findFirst().orElse(null);
    }

    private static PhotoPane photo() {
        return (PhotoPane) Present.of(shown()).getScene().getRoot().lookupAll("*").stream()
                .filter(PhotoPane.class::isInstance).findFirst().orElseThrow();
    }

    /** The viewer's button called {@code text}, as a screen reader says it. */
    private static Button button(Stage viewer, String text) throws InterruptedException {
        return (Button) PersonWindow.control(FxWait.fx(() -> viewer.getScene().getRoot()), text);
    }

    private double scale() throws InterruptedException {
        return FxWait.fx(() -> photo().zoom().scale());
    }

    private String title(Stage viewer) throws InterruptedException {
        return FxWait.fx(viewer::getTitle);
    }

    @Test
    @Covers({"media/MediaViewer.java:bar.viewer.zoomIn", "media/MediaViewer.java:bar.viewer.zoomOut", "media/MediaViewer.java:bar.viewer.fit", "media/MediaViewer.java:bar.viewer.actualSize",
            "media/MediaViewer.java:bar.viewer.rotate", "media/MediaViewer.java:bar.message.saveAs"})
    void theBarsButtonsZoomTurnAndSave() throws Exception {
        Stage v = viewer(1, 0);
        Person p = person();
        double fit = scale();
        Button in = button(v, I18n.t("viewer.zoomIn"));
        Person.reachable(in);
        p.press(in);
        assertEquals(fit * PhotoPane.STEP, scale(), 1e-6, "bigger");
        Button out = button(v, I18n.t("viewer.zoomOut"));
        Person.reachable(out);
        p.press(out);
        assertEquals(fit, scale(), 1e-6, "smaller again");
        Button actual = button(v, I18n.t("viewer.actualSize"));
        Person.reachable(actual);
        p.press(actual);
        assertEquals(100, (int) FxWait.fx(() -> photo().zoom().percent()), "its real size");
        Button fitIt = button(v, I18n.t("viewer.fitHelp"));
        Person.reachable(fitIt);
        p.press(fitIt);
        assertTrue(FxWait.fx(() -> photo().zoom().isFitted()), "the whole picture again");
        Button turn = button(v, I18n.t("viewer.rotate"));
        Person.reachable(turn);
        p.press(turn);
        assertEquals(90.0, (double) FxWait.fx(() -> photo().view().getRotate()));
        Button save = button(v, I18n.t("message.saveAs"));
        Person.reachable(save);
        p.press(save);
        assertEquals(1, saves.get(), "the picture's own save");
        assertTrue(FxWait.fx(v::isShowing), "pressing its buttons never closes it");
    }

    @Test
    @Covers({"media/MediaViewer.java:show.viewer.previous", "media/MediaViewer.java:show.viewer.next"})
    void theSideButtonsStepThroughThePictures() throws Exception {
        Stage v = viewer(3, 1);
        Person p = person();
        Button next = button(v, I18n.t("viewer.next"));
        Button prev = button(v, I18n.t("viewer.previous"));
        Person.reachable(next);
        Person.reachable(prev);
        p.press(next);
        FxWait.until("the third", () -> "foto3".equals(v.getTitle()));
        assertTrue(FxWait.fx(next::isDisabled), "none after the last");
        p.press(prev);
        FxWait.until("the second", () -> "foto2".equals(v.getTitle()));
        p.press(prev);
        FxWait.until("the first", () -> "foto1".equals(v.getTitle()));
        assertTrue(FxWait.fx(prev::isDisabled), "none before the first");
    }

    @Test
    @Covers("media/MediaViewer.java:show.video.fullScreen")
    void theFullScreenButtonFillsTheScreenAndBack() throws Exception {
        Stage v = viewer(1, 0);
        Button full = button(v, I18n.t("video.fullScreen"));
        Person.reachable(full);
        person().press(full);
        FxWait.until("full screen", v::isFullScreen);
        person().press(button(v, I18n.t("video.exitFullScreen")));
        FxWait.until("a window again", () -> !v.isFullScreen());
        assertTrue(FxWait.fx(v::isShowing));
    }

    @Test
    @Covers({"media/PhotoPane.java:PhotoPane.setOnMousePressed", "media/PhotoPane.java:PhotoPane.setOnMouseDragged",
            "media/PhotoPane.java:PhotoPane.setOnMouseClicked"})
    void thePictureDragsDoubleClicksAndAClickBesideItCloses() throws Exception {
        Stage v = viewer(1, 0);
        Person p = person();
        PhotoPane pane = FxWait.fx(MediaViewerPressUiTest::photo);
        Node picture = FxWait.fx(pane::view);
        p.doublePress(picture);
        assertEquals(100, (int) FxWait.fx(() -> pane.zoom().percent()), "a double click: its real size");
        double left = FxWait.fx(() -> pane.view().getLayoutX());
        p.drag(picture, -50, 0);
        assertEquals(left - 50, FxWait.fx(() -> pane.view().getLayoutX()), 1.5, "dragged with the pointer");
        double top = FxWait.fx(() -> pane.view().getLayoutY());
        p.drag(picture, 0, -40);
        assertEquals(top - 40, FxWait.fx(() -> pane.view().getLayoutY()), 1.5, "and up");
        assertEquals(left - 50, FxWait.fx(() -> pane.view().getLayoutX()), 1.5, "not sideways");
        assertTrue(FxWait.fx(v::isShowing), "the end of a drag is no click beside it");
        p.doublePress(picture);
        assertTrue(FxWait.fx(() -> pane.zoom().isFitted()), "and back");
        p.pressAt(pane, 2, 2); // the pane's corner: beside the fitted picture, which is wider than it's tall
        FxWait.until("a click beside the picture closes the viewer", () -> !v.isShowing());
    }

    @Test
    @Covers("media/PhotoPane.java:PhotoPane.setOnScroll")
    void theWheelZoomsInAndOutWhereThePointerIs() throws Exception {
        viewer(1, 0);
        Person p = person();
        PhotoPane pane = FxWait.fx(MediaViewerPressUiTest::photo);
        Node picture = FxWait.fx(pane::view);
        int fitted = FxWait.fx(() -> pane.zoom().percent());
        javafx.geometry.Point2D middle = FxWait.fx(() -> middleOf(picture));
        p.wheel(picture, -3); // the pointer on the picture's middle
        int bigger = FxWait.fx(() -> pane.zoom().percent());
        assertTrue(bigger > fitted, "the wheel towards the start zooms in: " + fitted + " → " + bigger);
        javafx.geometry.Point2D after = FxWait.fx(() -> middleOf(picture));
        assertEquals(middle.getX(), after.getX(), 2.0, "around the pointer: what was under it still is");
        assertEquals(middle.getY(), after.getY(), 2.0);
        p.wheel(picture, 3);
        assertEquals(fitted, (int) FxWait.fx(() -> pane.zoom().percent()), 1.0, "and back out by as much");
    }

    private static javafx.geometry.Point2D middleOf(Node n) {
        javafx.geometry.Bounds b = n.localToScreen(n.getBoundsInLocal());
        return new javafx.geometry.Point2D(b.getCenterX(), b.getCenterY());
    }

    @Test
    @Covers("media/MediaViewer.java:show.area.setOnMouseClicked")
    void aClickBesideTheSpinnerClosesAViewerStillLoading() throws Exception {
        FxWait.onFx(() -> MediaViewer.show(Present.of(owner).stage, new CompletableFuture<>(), "cargando", saves::incrementAndGet));
        FxWait.until("the viewer is up", () -> shown() != null);
        Stage v = Present.of(FxWait.fx(MediaViewerPressUiTest::shown));
        Node area = FxWait.fx(() -> v.getScene().getRoot().lookup(".progress-indicator").getParent());
        FxWait.settled();
        person().pressAt(area, 5, 5);
        FxWait.until("closed", () -> !v.isShowing());
    }

    @Test
    @Covers({"key:PICTURE_BIGGER", "key:PICTURE_SMALLER", "key:FIT", "key:ACTUAL_SIZE", "key:ROTATE", "key:PAN_LEFT",
            "key:PAN_RIGHT", "key:PAN_UP", "key:PAN_DOWN", "key:FULL_SCREEN"})
    void theKeysZoomMoveAndTurnThePicture() throws Exception {
        Stage v = viewer(1, 0);
        Person p = person();
        double fit = scale();
        p.keys(KeyCode.EQUALS);
        assertEquals(fit * PhotoPane.STEP, scale(), 1e-6, "+ (=)");
        p.keys(KeyCode.MINUS);
        assertEquals(fit, scale(), 1e-6, "-");
        p.keys(KeyCode.DIGIT1);
        assertEquals(100, (int) FxWait.fx(() -> photo().zoom().percent()), "1: real size");
        double x = FxWait.fx(() -> photo().view().getLayoutX());
        double y = FxWait.fx(() -> photo().view().getLayoutY());
        p.keys(KeyCode.RIGHT);
        assertTrue(FxWait.fx(() -> photo().view().getLayoutX()) < x, "→ moves it while zoomed in");
        p.keys(KeyCode.LEFT);
        assertEquals(x, FxWait.fx(() -> photo().view().getLayoutX()), 1e-6, "← back");
        p.keys(KeyCode.DOWN);
        assertTrue(FxWait.fx(() -> photo().view().getLayoutY()) < y, "↓");
        p.keys(KeyCode.UP);
        assertEquals(y, FxWait.fx(() -> photo().view().getLayoutY()), 1e-6, "↑ back");
        p.keys(KeyCode.DIGIT0);
        assertTrue(FxWait.fx(() -> photo().zoom().isFitted()), "0: fitted");
        p.keys(KeyCode.R);
        assertEquals(90.0, (double) FxWait.fx(() -> photo().view().getRotate()), "R turns it");
        p.keys(KeyCode.F);
        FxWait.until("F: full screen", v::isFullScreen);
        p.keys(KeyCode.ESCAPE);
        FxWait.until("Esc leaves full screen first", () -> !v.isFullScreen());
        assertTrue(FxWait.fx(v::isShowing));
        p.keys(KeyCode.ESCAPE);
        FxWait.until("then closes", () -> !v.isShowing());
    }

    @Test
    @Covers({"key:PREVIOUS", "key:NEXT", "key:FIRST", "key:LAST"})
    void theKeysStepThroughThePictures() throws Exception {
        Stage v = viewer(4, 1);
        Person p = person();
        p.keys(KeyCode.RIGHT);
        FxWait.until("→: the next", () -> "foto3".equals(v.getTitle()));
        p.keys(KeyCode.LEFT);
        FxWait.until("←: the one before", () -> "foto2".equals(v.getTitle()));
        p.keys(KeyCode.PAGE_DOWN);
        FxWait.until("Page Down: the next", () -> "foto3".equals(v.getTitle()));
        p.keys(KeyCode.PAGE_UP);
        FxWait.until("Page Up: the one before", () -> "foto2".equals(v.getTitle()));
        p.keys(KeyCode.END);
        FxWait.until("End: the last", () -> "foto4".equals(v.getTitle()));
        p.keys(KeyCode.HOME);
        FxWait.until("Home: the first", () -> "foto1".equals(v.getTitle()));
        assertFalse(title(v).isEmpty());
    }
}

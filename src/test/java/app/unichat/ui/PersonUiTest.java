package app.unichat.ui;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link Person} does what a hand does, and its checks catch what broke for real: a popup closing as the pointer leaves. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PersonUiTest {
    private @Nullable PersonStage at;
    private final AtomicInteger pressed = new AtomicInteger();
    private final List<String> chosen = new CopyOnWriteArrayList<>();
    private @Nullable Button plain;
    private @Nullable Button hoverOnly;
    private @Nullable Button anchored;
    private @Nullable TextField field;
    private @Nullable HBox row;
    private @Nullable Button far;
    private javafx.scene.control.@Nullable Slider slider;
    private javafx.scene.layout.@Nullable Pane pad;
    /** Where the pad was pressed (its own coordinates), and each click's count. */
    private final List<String> padHeard = new CopyOnWriteArrayList<>();

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        javafx.scene.Parent root = FxWait.fx(() -> {
            Button pl = new Button("Plain");
            pl.setOnAction(e -> pressed.incrementAndGet());
            TextField f = new TextField();
            // A row's bar shown only while the pointer is on the row, as a message's hover bar was: its menu anchored to it.
            Button hover = new Button("Hover only");
            HBox r = new HBox(10, new javafx.scene.control.Label("A row"), hover);
            r.setPrefHeight(40);
            hover.visibleProperty().bind(r.hoverProperty());
            hover.setOnAction(e -> menu("hover").show(hover, javafx.geometry.Side.BOTTOM, 0, 0));
            // The same anchored to something that stays: what the fix does.
            Button anchor = new Button("Anchored");
            anchor.setOnAction(e -> menu("anchored").show(anchor, javafx.geometry.Side.BOTTOM, 0, 0));
            anchor.setContextMenu(menu("right"));
            anchor.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
                if (e.getCode() == KeyCode.F2) menu("keys").show(anchor, javafx.geometry.Side.BOTTOM, 0, 0);
            });
            // A button below what a small scroll pane shows: only the wheel brings it into sight.
            Button fa = new Button("Far");
            fa.setOnAction(e -> pressed.addAndGet(100));
            javafx.scene.layout.Region above = new javafx.scene.layout.Region();
            above.setPrefHeight(300);
            javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(new VBox(above, fa));
            scroll.setPrefHeight(60);
            javafx.scene.control.Slider sl = new javafx.scene.control.Slider(0, 100, 0);
            javafx.scene.layout.Pane pd = new javafx.scene.layout.Pane();
            pd.setPrefSize(200, 50);
            pd.setMaxSize(200, 50); // its middle where the test says, however wide the window lays it out
            pd.setOnMousePressed(e -> padHeard.add("pressed " + Math.round(e.getX()) + "," + Math.round(e.getY())));
            pd.setOnMouseClicked(e -> padHeard.add("clicked " + e.getClickCount()));
            far = fa;
            slider = sl;
            pad = pd;
            plain = pl;
            field = f;
            hoverOnly = hover;
            row = r;
            anchored = anchor;
            return new VBox(10, pl, f, r, anchor, scroll, sl, pd);
        });
        at = PersonStage.show(root, 400, 400);
    }

    private ContextMenu menu(String name) {
        MenuItem one = new MenuItem(name + " one");
        one.setOnAction(e -> chosen.add(name + " one"));
        return new ContextMenu(one, new MenuItem(name + " two"));
    }

    @AfterEach
    void close() throws Exception {
        if (at != null) at.close();
    }

    private Person p() {
        return java.util.Objects.requireNonNull(at).person;
    }

    @Test
    void aPressFiresTheButtonOnceAsTheButtonIsLetGo() throws Exception {
        p().press(java.util.Objects.requireNonNull(plain));
        assertEquals(1, pressed.get());
    }

    @Test
    void aPopupThatClosesAsThePointerLeavesIsCaught() throws Exception {
        p().hover(java.util.Objects.requireNonNull(row));
        Person.Opened menu = p().opens(java.util.Objects.requireNonNull(hoverOnly));
        AssertionError caught = assertThrows(AssertionError.class, menu::staysWhilePointerLeaves);
        assertTrue(String.valueOf(caught.getMessage()).contains("closed as the pointer left"), caught.getMessage());
    }

    @Test
    void aPopupAnchoredToWhatStaysPassesAndClosesWithEsc() throws Exception {
        Person.Opened menu = p().opens(java.util.Objects.requireNonNull(anchored)).staysWhilePointerLeaves();
        assertEquals(List.of("anchored one", "anchored two"), FxWait.fx(menu::texts));
        menu.dismiss();
        assertFalse(FxWait.fx(menu.popup::isShowing));
    }

    /**
     * A press on a button's icon that the press itself replaces (play becomes pause) is the button's: what it reached is
     * judged as it's heard, not after, once the icon it reached is no longer in it (the video bar's buttons failed so).
     */
    @Test
    void aPressOnAnIconThePressReplacesIsTheButtons() throws Exception {
        Button pl = java.util.Objects.requireNonNull(plain);
        FxWait.onFx(() -> {
            javafx.scene.layout.Region icon = new javafx.scene.layout.Region();
            icon.setPrefSize(40, 40);
            pl.setGraphic(icon);
            pl.setText("");
            pl.setOnAction(e -> {
                pressed.incrementAndGet();
                javafx.scene.layout.Region other = new javafx.scene.layout.Region();
                other.setPrefSize(40, 40);
                pl.setGraphic(other);
            });
        });
        FxWait.settled();
        p().press(pl);
        assertEquals(1, pressed.get());
    }

    /** A press on what something else covers reaches the cover, and says so: a test never passes through an overlay. */
    @Test
    void aPressOnWhatsCoveredFails() throws Exception {
        Button pl = java.util.Objects.requireNonNull(plain);
        javafx.stage.Stage cover = FxWait.fx(() -> {
            javafx.geometry.Bounds b = pl.localToScreen(pl.getBoundsInLocal());
            javafx.stage.Stage c = new javafx.stage.Stage();
            c.setScene(new javafx.scene.Scene(new javafx.scene.layout.Pane(), b.getWidth() + 20, b.getHeight() + 20));
            c.setX(b.getMinX() - 10);
            c.setY(b.getMinY() - 10);
            c.setOpacity(0);
            c.show();
            return c;
        });
        try {
            AssertionError caught = assertThrows(AssertionError.class, () -> p().press(pl));
            assertTrue(String.valueOf(caught.getMessage()).contains("the press reached"), caught.getMessage());
        } finally {
            FxWait.onFx(cover::close);
        }
    }

    /** Two people closed in either order: each heard what the UI thread threw while it was open, and the thread is given its own handler back. */
    @Test
    void peopleClosedInAnyOrderEachHearTheUiThreadAndGiveItsHandlerBack() throws Exception {
        Thread.UncaughtExceptionHandler people = FxWait.fx(() -> Thread.currentThread().getUncaughtExceptionHandler());
        Person second = new Person();
        p().close();
        FxWait.onFx(() -> Platform.runLater(() -> { throw new IllegalStateException("thrown with only the second open"); }));
        AssertionError caught = assertThrows(AssertionError.class, second::close);
        assertTrue(String.valueOf(caught.getMessage()).contains("thrown with only the second open"), caught.getMessage());
        assertNotSame(people, FxWait.fx(() -> Thread.currentThread().getUncaughtExceptionHandler()), "the thread's own handler, back");
    }

    /**
     * The headless platform failing to copy a frame (JavaFX 27's {@code HeadlessWindow.blit}, now and then on CI) is its own
     * fault: a window's test isn't failed for it, while what a window throws still fails it.
     */
    @Test
    void theHeadlessPlatformsOwnFaultFailsNoTestButAWindowsDoes() throws Exception {
        p().close(); // only the people made here hear the thread
        Person first = new Person();
        FxWait.onFx(() -> Platform.runLater(() -> {
            IndexOutOfBoundsException blit = new IndexOutOfBoundsException("a frame of another size");
            blit.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("java.nio.Buffer", "checkIndex", "Buffer.java", 767),
                new StackTraceElement("com.sun.glass.ui.headless.HeadlessWindow", "blit", "HeadlessWindow.java", 333),
                new StackTraceElement("com.sun.glass.ui.View", "uploadPixels", "View.java", 795)});
            throw blit;
        }));
        FxWait.settled();
        first.close(); // heard nothing to fail for
        Person second = new Person();
        FxWait.onFx(() -> Platform.runLater(() -> { throw new IndexOutOfBoundsException("the window's own"); }));
        FxWait.settled();
        AssertionError caught = assertThrows(AssertionError.class, second::close);
        assertTrue(String.valueOf(caught.getMessage()).contains("IndexOutOfBounds"), caught.getMessage());
    }

    /** A row drawn again as its menu opens, the menu coming a frame after: it's still what the press opened. */
    @Test
    void aMenuThatComesAFrameAfterItsOpenerWasDrawnAgainIsWhatItOpened() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> {
            javafx.geometry.Bounds b = a.localToScreen(a.getBoundsInLocal());
            javafx.stage.Window w = a.getScene().getWindow();
            ((javafx.scene.layout.Pane) a.getParent()).getChildren().remove(a);
            new javafx.animation.AnimationTimer() {
                private int frames;

                @Override public void handle(long now) {
                    if (++frames < 4) return; // after the press has settled: only the second look sees it
                    stop();
                    menu("late").show(w, b.getMinX(), b.getMaxY());
                }
            }.start();
        }));
        Person.Opened menu = p().opens(a);
        assertEquals(List.of("late one", "late two"), FxWait.fx(menu::texts));
        menu.dismiss();
    }

    /** The window closing as its button is pressed, nothing opening: it fails at once, not at JUnit's limit. */
    @Test
    void anOpenerWhoseWindowClosesBeforeAnythingOpensFailsAtOnce() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> a.getScene().getWindow().hide()));
        AssertionError e = assertThrows(AssertionError.class, () -> p().opens(a));
        assertTrue(String.valueOf(e.getMessage()).contains("its window closed"), e.getMessage());
    }

    /** Only that one fault is the platform's: another error from its classes, or another error from blit, is a window's to answer for. */
    @Test
    void anyOtherErrorFromTheHeadlessPlatformStillFails() {
        StackTraceElement blit = new StackTraceElement("com.sun.glass.ui.headless.HeadlessWindow", "blit", "HeadlessWindow.java", 333);
        StackTraceElement view = new StackTraceElement("com.sun.glass.ui.headless.HeadlessView", "_uploadPixels", "HeadlessView.java", 95);
        assertTrue(Person.headlessPlatforms(thrown(new IndexOutOfBoundsException(), blit)));
        assertFalse(Person.headlessPlatforms(thrown(new IllegalStateException(), blit)), "another kind of error from blit");
        assertFalse(Person.headlessPlatforms(thrown(new IndexOutOfBoundsException(), view)), "the same kind from another of its classes");
    }

    private static Throwable thrown(Throwable e, StackTraceElement first) {
        e.setStackTrace(new StackTraceElement[] {new StackTraceElement("java.nio.Buffer", "checkIndex", "Buffer.java", 767), first});
        return e;
    }

    /** What moves into place a frame after it's found (a panel laid out late) is pressed where it ends, not where it was. */
    @Test
    void aPressWaitsForWhatMovesIntoPlace() throws Exception {
        Button pl = java.util.Objects.requireNonNull(plain);
        int before = pressed.get();
        FxWait.onFx(() -> new javafx.animation.AnimationTimer() {
            private int frames;

            @Override public void handle(long now) {
                if (++frames < 2) return;
                pl.setTranslateX(150); // the frame after the test found it
                stop();
            }
        }.start());
        p().press(pl);
        assertEquals(before + 1, pressed.get(), "pressed where it went");
    }

    /** What opened a menu drawn again meanwhile, as a row the list redrew: the pointer leaves from the window it was in. */
    @Test
    void aPopupWhoseOpenerWasDrawnAgainIsLeftFromItsWindow() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> {
            javafx.geometry.Bounds b = a.localToScreen(a.getBoundsInLocal());
            menu("redrawn").show(a.getScene().getWindow(), b.getMinX(), b.getMaxY()); // on the window, as MessageRowView's
            ((javafx.scene.layout.Pane) a.getParent()).getChildren().remove(a);
        }));
        Person.Opened menu = p().opens(a);
        assertNull(FxWait.fx(a::getScene), "its opener is gone");
        menu.staysWhilePointerLeaves();
        assertEquals(List.of("redrawn one", "redrawn two"), FxWait.fx(menu::texts));
        menu.dismiss();
    }

    /** What was pressed is taken down and opens nothing (a video bar the player's failure took away): it fails at once, saying so. */
    @Test
    void anOpenerTakenDownBeforeAnythingOpensFailsAtOnce() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> ((javafx.scene.layout.Pane) a.getParent()).getChildren().remove(a)));
        AssertionError e = assertThrows(AssertionError.class, () -> p().opens(a));
        assertTrue(String.valueOf(e.getMessage()).contains("left its window before anything opened"), e.getMessage());
    }

    /** The pointer onto the menu opened its submenu (a row's "Carpetas"): Esc closes that, then the menu, as a person goes on pressing. */
    @Test
    void aSubmenuOpenedOnTheWayIsClosedFirst() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> new ContextMenu(new javafx.scene.control.Menu("folders", null, new MenuItem("inner")))
                .show(a, javafx.geometry.Side.BOTTOM, 0, 0)));
        Person.Opened menu = p().opens(a).staysWhilePointerLeaves();
        FxWait.until("its submenu opens under the pointer", () -> javafx.stage.Window.getWindows().stream()
                .filter(javafx.stage.Window::isShowing).count() == 3);
        menu.dismiss();
    }

    @Test
    void anItemChosenWithThePointerDoesItsThingAndClosesTheMenu() throws Exception {
        Person.Opened menu = p().opensByRightPress(java.util.Objects.requireNonNull(anchored));
        menu.choose("right one");
        menu.closed();
        assertEquals(List.of("right one"), chosen);
    }

    @Test
    void keysTypeIntoWhatHasTheKeyboardAndTabReachesTheNextControl() throws Exception {
        TextField f = java.util.Objects.requireNonNull(field);
        p().press(f);
        p().type("Hola mundo");
        assertEquals("Hola mundo", FxWait.fx(f::getText));
        p().shortcut(KeyCode.A);
        assertEquals("Hola mundo", FxWait.fx(f::getSelectedText), "the shortcut's A selects it all, on any system");
        p().tabTo(java.util.Objects.requireNonNull(anchored));
        Person.reachable(java.util.Objects.requireNonNull(anchored));
    }

    @Test
    void whatIsThrownOnTheUiThreadFailsThePerson() throws Exception {
        FxWait.onFx(() -> java.util.Objects.requireNonNull(plain).setOnAction(e -> { throw new IllegalStateException("broken"); }));
        p().press(java.util.Objects.requireNonNull(plain));
        AssertionError caught = assertThrows(AssertionError.class, p()::noErrors);
        assertInstanceOf(IllegalStateException.class, caught.getCause());
        assertEquals(List.of(caught.getCause()), p().takeErrors(), "taken: its throw was this test's point");
        p().noErrors();
    }

    @Test
    void theWheelBringsWhatTheScrollPaneCutsOffIntoSightAndThePressReachesIt() throws Exception {
        Button f = java.util.Objects.requireNonNull(far);
        p().scrollTo(f);
        p().press(f);
        assertEquals(100, pressed.get());
    }

    @Test
    void aDragMovesTheSliderAndPressesLandWhereThePointerIs() throws Exception {
        javafx.scene.control.Slider sl = java.util.Objects.requireNonNull(slider);
        javafx.scene.Node thumb = app.unichat.Present.of(FxWait.<javafx.scene.@Nullable Node, RuntimeException>fx(() -> sl.lookup(".thumb")));
        double before = FxWait.fx(() -> thumb.localToScreen(thumb.getBoundsInLocal()).getCenterX());
        p().drag(thumb, 120, 0);
        // The thumb went all the way with the pointer, not only its first step (the headless robot's drags held no button).
        assertEquals(before + 120, FxWait.fx(() -> thumb.localToScreen(thumb.getBoundsInLocal()).getCenterX()), 2, "value " + FxWait.fx(sl::getValue));
        javafx.scene.layout.Pane pd = java.util.Objects.requireNonNull(pad);
        p().pressAt(pd, 10, 20);
        p().pressHere();
        p().doublePress(pd);
        // Where each press landed; how a press counts with the one before is the system's (Windows counts the press
        // here, quick on the same spot, as a double), but a double press always ends as one.
        assertEquals(List.of("pressed 10,20", "pressed 10,20", "pressed 100,25", "pressed 100,25"),
                padHeard.stream().filter(h -> h.startsWith("pressed")).toList());
        assertEquals("clicked 2", padHeard.getLast(), "the double press: " + padHeard);
    }

    @Test
    void leavingTakesThePointerOffTheWindow() throws Exception {
        Button pl = java.util.Objects.requireNonNull(plain);
        p().hover(pl);
        assertTrue(FxWait.fx(pl::isHover));
        p().leave(pl);
        assertFalse(FxWait.fx(() -> pl.getScene().getRoot().isHover()), "off the window altogether");
    }

    @Test
    void theMenuKeyAndAControlsOwnKeyOpenItsMenus() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        p().tabTo(a);
        Person.Opened right = p().opensByMenuKey(a);
        assertEquals(List.of("right one", "right two"), FxWait.fx(right::texts));
        right.dismiss();
        Person.Opened keys = p().opensByKeys(a, KeyCode.F2);
        assertEquals(List.of("keys one", "keys two"), FxWait.fx(keys::texts));
        keys.dismiss();
    }

    @Test
    void whatOpenedSomeOtherWayIsFollowedAndAPressElsewhereClosesIt() throws Exception {
        Button pl = java.util.Objects.requireNonNull(plain);
        FxWait.onFx(() -> menu("from").show(pl, javafx.geometry.Side.BOTTOM, 0, 0));
        p().openFrom(pl).dismissByPressing(java.util.Objects.requireNonNull(field));
        assertEquals(0, pressed.get(), "the press that closed it went nowhere else");
    }

    @Test
    void aSubmenusItemIsChosenThroughIt() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> {
            MenuItem inner = new MenuItem("inner");
            inner.setOnAction(x -> chosen.add("inner"));
            new ContextMenu(new MenuItem("first"), new javafx.scene.control.Menu("folders", null, inner)).show(a, javafx.geometry.Side.BOTTOM, 0, 0);
        }));
        Person.Opened menu = p().opens(a);
        menu.submenu("folders").choose("inner");
        menu.closed();
        assertEquals(List.of("inner"), chosen);
    }
}

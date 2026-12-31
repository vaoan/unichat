package app.unichat.ui.desktop;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

/** ⌘` from one window brings the next one forward, and ⌘⇧` the previous. Real display: focus is the point. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AppWindowsUiTest {
    private Runnable uninstall = () -> { };

    @AfterEach
    void letGo() throws InterruptedException {
        FxWait.onFx(() -> uninstall.run()); // run again when the test did: a second stop does nothing
    }

    @Test
    void commandBackquoteMovesBetweenTheWindows() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        Stage[] s = FxWait.fx(() -> {
            Stage main = new Stage();
            main.setScene(new Scene(new StackPane(), 300, 200));
            main.setTitle("main");
            main.show();
            uninstall = AppWindows.install(main);
            Stage photo = new Stage();
            photo.setScene(new Scene(new StackPane(), 300, 200));
            photo.setTitle("photo");
            photo.show();
            main.toFront();
            main.requestFocus();
            return new Stage[] {main, photo};
        });
        // Every window takes the shortcut (a test process never gets the focus, so it's checked by what's reached).
        for (Stage st : s) org.junit.jupiter.api.Assertions.assertTrue(taken(st), "taken by the shortcut in " + st.getTitle());
        // Other tests' windows may be open too: the order is checked among these two. Which one has the focus is up to
        // the system, so what's expected is worked out from it in the same step.
        java.util.List<javafx.stage.Window> mine = java.util.List.of(s);
        for (boolean backwards : new boolean[] {false, true}) {
            Stage[] expectedAndGot = FxWait.fx(() -> {
                Stage other = s[1].isFocused() ? s[0] : s[1];
                return new Stage[] {other, AppWindows.next(mine, backwards)};
            });
            org.junit.jupiter.api.Assertions.assertSame(expectedAndGot[0], expectedAndGot[1], "with two, either way is the other one");
        }
        // Stopped, it leaves every window as it found it: their keys are their own again, and a window shown later too.
        FxWait.onFx(() -> uninstall.run());
        Stage later = FxWait.fx(() -> {
            Stage l = new Stage();
            l.setScene(new Scene(new StackPane(), 300, 200));
            l.show();
            return l;
        });
        for (Stage st : new Stage[] {s[0], s[1], later}) {
            org.junit.jupiter.api.Assertions.assertFalse(taken(st), "its own key again in " + st.getTitle());
        }
        FxWait.onFx(() -> {
            s[0].hide();
            s[1].hide();
            later.hide();
        });
    }

    /**
     * While the windows are watched, one hidden and shown again is watched again (its keys still taken), and once closed
     * nothing of the watching holds it: a closed viewer's stage, scene and pictures are let go.
     */
    @Test
    void aWindowShownAgainIsWatchedAndOneClosedIsLetGo() throws Exception {
        app.unichat.ui.PersonWindow.toolkit();
        Platform.setImplicitExit(false);
        Stage main = FxWait.fx(() -> shown("main"));
        uninstall = FxWait.fx(() -> AppWindows.install(main));
        java.lang.ref.WeakReference<Stage> viewer = FxWait.fx(() -> new java.lang.ref.WeakReference<>(shown("viewer")));
        FxWait.onFx(() -> app.unichat.Present.of(viewer.get()).hide());
        FxWait.onFx(() -> app.unichat.Present.of(viewer.get()).show());
        org.junit.jupiter.api.Assertions.assertTrue(taken(app.unichat.Present.of(viewer.get())), "shown again, still watched");
        FxWait.onFx(() -> app.unichat.Present.of(viewer.get()).close());
        FxWait.settled();
        org.junit.jupiter.api.Assertions.assertTrue(app.unichat.Collected.collected(viewer), "closed, nothing of the watching holds it");
        FxWait.onFx(main::hide);
    }

    private static Stage shown(String title) {
        Stage st = new Stage();
        st.setScene(new Scene(new StackPane(), 300, 200));
        st.setTitle(title);
        st.show();
        return st;
    }

    /** Whether the shortcut ⌘` sent in {@code st} is taken before its own content hears it. */
    private static boolean taken(Stage st) throws InterruptedException {
        boolean[] reached = {false};
        FxWait.onFx(() -> {
            st.getScene().getRoot().addEventHandler(KeyEvent.KEY_PRESSED, e -> reached[0] = true);
            Event.fireEvent(st.getScene().getRoot(),
                    // The shortcut key: ⌘ on a Mac, Ctrl elsewhere; both held so it's pressed on any system.
                    new KeyEvent(KeyEvent.KEY_PRESSED, "`", "`", KeyCode.BACK_QUOTE, false, true, false, true));
        });
        return !reached[0];
    }
}

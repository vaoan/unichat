package app.unichat.ui.desktop;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Shortcuts;
import javafx.beans.InvalidationListener;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Scene;
import javafx.scene.input.KeyEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Moving between Unichat's own windows (the main one, photos, videos, settings): ⌘` / ⌘⇧` (Ctrl on Windows) from any of
 * them, the Mac's shortcut for the windows of one app, which macOS only gives apps with a Window menu. While any window
 * besides the main one is open there's a Dock icon ({@link DockIcon}), so ⌘Tab reaches the app. Menus that open are
 * handed to {@link MenuDismiss}.
 */
public final class AppWindows {
    /**
     * Key of a window's {@code getProperties()} marking it as one nobody looks at (a notification card): it is on
     * screen, but it doesn't make anyone see Unichat ({@link #onScreen}).
     */
    public static final String NOT_LOOKED_AT = "unichat.notLookedAt";

    private static final EventHandler<KeyEvent> KEYS = e -> {
        KeyAction a = cycle(e);
        if (a != KeyAction.NONE) {
            e.consume();
            next(Window.getWindows(), a == KeyAction.PREVIOUS_WINDOW);
        }
    };

    private AppWindows() {}

    /**
     * Watches every window from now on, until the returned stop runs (a test's window leaves it as it found it); {@code main}
     * is the one that doesn't count for the Dock icon.
     */
    public static Runnable install(Stage main) {
        Map<Window, Runnable> watched = new HashMap<>(); // a window hidden leaves the list: its stop runs, nothing holds it
        for (Window w : Window.getWindows()) watched.put(w, watch(w));
        ListChangeListener<Window> list = c -> {
            while (c.next()) {
                for (Window w : c.getRemoved()) {
                    Runnable stop = watched.remove(w);
                    if (stop != null) stop.run();
                }
                for (Window w : c.getAddedSubList()) watched.computeIfAbsent(w, AppWindows::watch);
            }
            DockIcon.setOtherWindows(Window.getWindows().stream().anyMatch(w -> w != main && counts(w)));
        };
        Window.getWindows().addListener(list);
        return () -> {
            Window.getWindows().removeListener(list);
            watched.values().forEach(Runnable::run);
            watched.clear();
        };
    }

    /**
     * Calls {@code to} with whether any window is on screen ({@link #onScreen}), now and on each change, until the
     * returned stop runs. FX thread. Hidden windows leave {@code Window.getWindows()}, so only those in it are asked.
     */
    public static Runnable watchShown(Consumer<Boolean> to) {
        InvalidationListener check = o -> to.accept(Window.getWindows().stream().anyMatch(AppWindows::onScreen));
        ListChangeListener<Window> list = c -> {
            while (c.next()) {
                for (Window w : c.getRemoved()) follow(w, check, false);
                for (Window w : c.getAddedSubList()) follow(w, check, true);
            }
            check.invalidated(null);
        };
        for (Window w : Window.getWindows()) follow(w, check, true);
        Window.getWindows().addListener(list);
        check.invalidated(null);
        return () -> {
            Window.getWindows().removeListener(list);
            for (Window w : Window.getWindows()) follow(w, check, false);
        };
    }

    private static void follow(Window w, InvalidationListener check, boolean on) {
        if (on) {
            w.showingProperty().addListener(check);
            if (w instanceof Stage s) s.iconifiedProperty().addListener(check);
        } else {
            w.showingProperty().removeListener(check);
            if (w instanceof Stage s) s.iconifiedProperty().removeListener(check);
        }
    }

    /** Watches {@code w}: its menu handed to {@link MenuDismiss}, its keys taken; what stops watching it. */
    private static Runnable watch(Window w) {
        if (w instanceof javafx.scene.control.ContextMenu menu) MenuDismiss.watch(menu);
        if (!(w instanceof Stage)) return () -> { };
        if (w.getScene() != null) attach(w.getScene());
        javafx.beans.value.ChangeListener<Scene> scenes = (o, a, s) -> {
            if (a != null) a.removeEventFilter(KeyEvent.KEY_PRESSED, KEYS);
            if (s != null) attach(s);
        };
        w.sceneProperty().addListener(scenes);
        return () -> {
            w.sceneProperty().removeListener(scenes);
            if (w.getScene() != null) w.getScene().removeEventFilter(KeyEvent.KEY_PRESSED, KEYS);
        };
    }

    private static void attach(Scene s) {
        s.removeEventFilter(KeyEvent.KEY_PRESSED, KEYS); // never twice
        s.addEventFilter(KeyEvent.KEY_PRESSED, KEYS);
    }

    /**
     * The core's next or previous window for {@code e} (⌘` on a US keyboard, the key beside Z or º on a Spanish Mac's),
     * or {@link KeyAction#NONE}: any of the app's windows, wherever its keyboard is.
     */
    static KeyAction cycle(KeyEvent e) {
        KeyAction a = Shortcuts.action(e, KeyState.of(KeyState.Zone.OTHER));
        return a == KeyAction.NEXT_WINDOW || a == KeyAction.PREVIOUS_WINDOW ? a : KeyAction.NONE;
    }

    /** Brings the next (or previous) of {@code windows} that's open forward; which one, or null. */
    static @Nullable Stage next(List<Window> windows, boolean backwards) {
        List<Window> open = windows.stream().filter(AppWindows::counts).toList();
        if (open.size() < 2) return null;
        int at = 0;
        for (int i = 0; i < open.size(); i++) if (open.get(i).isFocused()) at = i;
        if (!(open.get(step(at, open.size(), backwards)) instanceof Stage to)) return null;
        to.setIconified(false);
        to.toFront();
        to.requestFocus();
        return to;
    }

    static int step(int at, int count, boolean backwards) {
        return Math.floorMod(at + (backwards ? -1 : 1), count);
    }

    /** A real window on screen: not a menu, tooltip or popup. */
    private static boolean counts(Window w) {
        return w.isShowing() && !(w instanceof PopupWindow);
    }

    /** A window someone can see: one that {@link #counts}, not minimised, not marked {@link #NOT_LOOKED_AT}. */
    static boolean onScreen(Window w) {
        return counts(w) && !(w instanceof Stage s && s.isIconified())
                && !w.getProperties().containsKey(NOT_LOOKED_AT);
    }
}

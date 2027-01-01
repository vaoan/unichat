package app.unichat.ui;

import app.unichat.Present;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.robot.Robot;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A person at the window: one pointer and one keyboard (JavaFX's robot on the headless platform, never the person's
 * screen), moved, pressed and let go as a hand does, with what happens waited for ({@link FxWait#settled}) after each step.
 * A test makes one and closes it in its clean-up ({@link #close}; no AutoCloseable, whose close javac's lint wants
 * without an InterruptedException): each robot has a pointer of its own (a second one's press lands outside the window),
 * and whatever was thrown on the UI thread while it acted fails the test.
 */
public final class Person {
    private final Robot robot;
    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    /** Every person not closed yet: each hears what the UI thread throws while it's open (FX thread only). */
    private static final List<Person> OPEN = new ArrayList<>();
    /** The UI thread's own handler, given back once the last person closes (FX thread only). */
    private static final java.util.concurrent.atomic.AtomicReference<Thread.@Nullable UncaughtExceptionHandler> BEFORE =
            new java.util.concurrent.atomic.AtomicReference<>();

    public Person() throws InterruptedException {
        robot = FxWait.fx(Robot::new);
        FxWait.onFx(() -> {
            // One handler for every open person, so closing them in any order gives the thread its own back.
            if (OPEN.isEmpty()) {
                BEFORE.set(Thread.currentThread().getUncaughtExceptionHandler());
                Thread.currentThread().setUncaughtExceptionHandler((t, e) -> {
                    if (headlessPlatforms(e)) System.err.println("The headless platform's own fault, not the window's: " + e);
                    else OPEN.forEach(p -> p.failures.add(e));
                });
            }
            OPEN.add(this);
        });
    }

    /**
     * Whether {@code e} is the headless platform's one known fault, not the window's: JavaFX 27's {@code HeadlessWindow.blit}
     * copying a frame into a buffer of another size now and then (an {@link IndexOutOfBoundsException} whose first frame
     * past the JDK is {@code blit}, CI 2026-12-31). Anything else, whichever class threw it, fails the test.
     */
    static boolean headlessPlatforms(Throwable e) {
        return e instanceof IndexOutOfBoundsException && java.util.Arrays.stream(e.getStackTrace())
                .filter(f -> !f.getClassName().startsWith("java.") && !f.getClassName().startsWith("jdk."))
                .findFirst()
                .map(f -> f.getClassName().equals("com.sun.glass.ui.headless.HeadlessWindow") && f.getMethodName().equals("blit"))
                .orElse(false);
    }

    /** The pointer onto {@code n}'s middle, from wherever it was (it passes into it as a hand does: entered, moved). */
    public void hover(Node n) throws InterruptedException {
        Point2D p = still(n);
        moveTo(p.getX(), p.getY());
    }

    /**
     * {@code n}'s middle once it stays put over a settled turn: what's still sliding into place (the side panel as it opens,
     * the split moving) is reached where it ends, as a person waits for it. A press at its first place landed on the
     * split's divider, 500 px off (ChatColumnPressUiTest on Linux).
     */
    public static Point2D still(Node n) throws InterruptedException {
        Point2D at = FxWait.fx(() -> middle(n));
        for (int turns = 0;; turns++) {
            FxWait.settled();
            // Drawn again while it settled: the test finds what took its place, as a person aims at what's there now.
            if (FxWait.fx(() -> n.getScene() == null)) fail("it was drawn again before it stayed put, find it anew: " + n);
            Point2D now = FxWait.fx(() -> middle(n));
            if (now.equals(at)) return now;
            if (turns > 200) fail("it never stays put: " + n + ", last at " + now);
            at = now;
        }
    }

    /** The pointer onto {@code n}, pressed and let go there: the main button, each step on its own frame. */
    public void press(Node n) throws InterruptedException {
        press(n, MouseButton.PRIMARY);
    }

    /** The same with the other button: what opens a context menu. */
    public void rightPress(Node n) throws InterruptedException {
        press(n, MouseButton.SECONDARY);
    }

    /** The main button pressed and let go wherever the pointer is (a spot beside what's there, as on a dimmed screen). */
    public void pressHere() throws InterruptedException {
        pressAndLetGo(MouseButton.PRIMARY);
    }

    /** {@code n} pressed twice in a row, as a double click. */
    public void doublePress(Node n) throws InterruptedException {
        hover(n);
        act(() -> robot.mouseClick(MouseButton.PRIMARY));
        act(() -> robot.mouseClick(MouseButton.PRIMARY));
        FxWait.settled();
    }

    private void press(Node n, MouseButton button) throws InterruptedException {
        hover(n);
        assertTrue(FxWait.fx(() -> !n.isDisabled() && PersonWindow.shown(n)), "pressed while it can't be: " + n);
        // What the press reaches is what's on top at the pointer: n, or what's inside it, never what covers it.
        // Asked as it's heard: the press may change what n draws (a button's picture turning busy takes the old one out).
        List<Object> reached = new CopyOnWriteArrayList<>();
        List<Boolean> inN = new CopyOnWriteArrayList<>();
        javafx.event.EventHandler<MouseEvent> heard = e -> {
            reached.add(e.getTarget());
            inN.add(e.getTarget() instanceof Node r && inside(r, n));
        };
        javafx.scene.Scene scene = FxWait.fx(n::getScene);
        FxWait.onFx(() -> scene.addEventFilter(MouseEvent.MOUSE_PRESSED, heard));
        try {
            pressAndLetGo(button);
        } finally {
            FxWait.onFx(() -> scene.removeEventFilter(MouseEvent.MOUSE_PRESSED, heard));
        }
        assertTrue(inN.contains(true), "the press reached " + reached + ", not " + n);
    }

    /** Whether {@code r} is {@code n} or inside it. */
    private static boolean inside(Node r, Node n) {
        for (Node p = r; p != null; p = p.getParent()) if (p == n) return true;
        return false;
    }

    /** {@code button} pressed where the pointer is and let go, each step on its own frame. */
    private void pressAndLetGo(MouseButton button) throws InterruptedException {
        act(() -> robot.mousePress(button));
        FxWait.settled();
        act(() -> robot.mouseRelease(button));
        FxWait.settled();
    }

    /** The pointer onto {@code over} and the wheel turned {@code notches} (towards the end when positive, on most systems). */
    public void wheel(Node over, int notches) throws InterruptedException {
        hover(over);
        act(() -> turned(notches));
        FxWait.settled();
    }

    /**
     * The wheel turned over what scrolls {@code n} (each scroll pane it's in) until its middle is in that pane's view, as a
     * person brings a button cut off at a sheet's bottom into sight; fails when the wheel never does.
     */
    public void scrollTo(Node n) throws InterruptedException {
        for (Node p = FxWait.fx(n::getParent); p != null; p = FxWait.fx(p::getParent)) {
            if (!(p instanceof javafx.scene.control.ScrollPane pane)) continue;
            int way = FxWait.fx(() -> middle(n).getY() > middle(pane).getY()) ? 1 : -1;
            wheelUntil(pane, way, () -> inView(n, pane), () -> Math.abs(middle(n).getY() - middle(pane).getY()), n::toString);
        }
    }

    /**
     * The wheel turned over {@code over}, a notch at a time starting {@code way}, until {@code there}: the other way once a
     * turn takes {@code distance} further (which way a turn scrolls depends on the system). Fails, saying {@code what}
     * it was after, when the wheel never gets there.
     */
    public void wheelUntil(Node over, int way, FxWait.FxCall<Boolean, RuntimeException> there, FxWait.FxCall<Double, RuntimeException> distance,
            FxWait.FxCall<String, RuntimeException> what) throws InterruptedException {
        int turning = way;
        for (int turns = 0; !FxWait.fx(there); turns++) {
            if (turns > 200) fail("the wheel never brings " + FxWait.fx(what) + " into view");
            double before = FxWait.fx(distance);
            wheel(over, turning);
            if (FxWait.fx(distance) > before) turning = -turning;
        }
    }

    private static boolean inView(Node n, javafx.scene.control.ScrollPane pane) {
        Bounds view = pane.localToScreen(pane.getLayoutBounds());
        Bounds b = n.localToScreen(n.getBoundsInLocal());
        Bounds window = n.getScene() == null ? null : n.getScene().getRoot().localToScreen(n.getScene().getRoot().getLayoutBounds());
        return view != null && b != null && window != null && view.contains(b.getCenterX(), b.getCenterY())
                && window.contains(b.getCenterX(), b.getCenterY());
    }

    /** The main button pressed and let go at {@code x, y} of {@code n} (its own coordinates): a spot beside what's in it. */
    public void pressAt(Node n, double x, double y) throws InterruptedException {
        Point2D p = FxWait.fx(() -> n.localToScreen(x, y));
        moveTo(p.getX(), p.getY());
        pressAndLetGo(MouseButton.PRIMARY);
    }

    /** {@code n} pressed in its middle, the pointer moved {@code dx, dy} with the button down, a step at a time, and let go there: a drag. */
    public void drag(Node n, double dx, double dy) throws InterruptedException {
        Point2D from = still(n);
        moveTo(from.getX(), from.getY());
        act(() -> robot.mousePress(MouseButton.PRIMARY));
        FxWait.settled();
        for (int i = 1; i <= 4; i++) {
            double x = from.getX() + dx * i / 4;
            double y = from.getY() + dy * i / 4;
            act(() -> held(x, y));
            FxWait.settled();
        }
        act(() -> robot.mouseRelease(MouseButton.PRIMARY));
        FxWait.settled();
    }

    /**
     * The pointer to {@code (x, y)} with the main button held, as Glass's own platforms send it. The headless robot sends
     * its drags with no button down (JavaFX 27's {@code HeadlessRobot.mouseMove}: modifiers 0), so the scene let go of
     * what was pressed after the first step and a slider's thumb stopped there (a settings slider dragged half way told
     * 1.14 of 10). This is that drag with the button's mask, to the window the robot is over, the robot's pointer moved
     * along; nothing else of the platform's is skipped.
     */
    @SuppressWarnings({"PMD.AvoidAccessibilityAlteration", "lgtm[java/jdk-internal-api-access]"}) // the platform's own view and robot: nothing public sends a held drag; com.sun.glass is OpenJFX's, pinned in the pom, not the JDK's, and a change fails here by name
    private void held(double x, double y) {
        try {
            Object glass = field(robot, Robot.class, "peer");
            set(glass, "mouseX", x);
            set(glass, "mouseY", y);
            com.sun.glass.ui.Window w = (com.sun.glass.ui.Window) field(glass, glass.getClass(), "activeWindow");
            java.lang.reflect.Method notify = com.sun.glass.ui.View.class.getDeclaredMethod("notifyMouse",
                    int.class, int.class, int.class, int.class, int.class, int.class, int.class, boolean.class, boolean.class);
            notify.setAccessible(true);
            notify.invoke(w.getView(), com.sun.glass.events.MouseEvent.DRAG, com.sun.glass.events.MouseEvent.BUTTON_LEFT,
                    (int) x - w.getX(), (int) y - w.getY(), (int) x, (int) y, com.sun.glass.events.KeyEvent.MODIFIER_BUTTON_PRIMARY, false, false);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the headless platform changed: a drag with the button held can't be sent", e);
        }
    }

    /**
     * The wheel turned {@code notches} where the pointer is, as the robot turns it (a notch towards the start is +1, 40
     * px), but at the right spot: the headless robot sends its wheel at the pointer's screen coordinates as if they were
     * the window's own (JavaFX 27's {@code HeadlessRobot.mouseWheel}), so it scrolled what lay a window's offset below
     * the pointer, and a scroll pane under it never moved.
     */
    @SuppressWarnings({"PMD.AvoidAccessibilityAlteration", "lgtm[java/jdk-internal-api-access]"}) // the platform's own view: nothing public sends a wheel there; com.sun.glass is OpenJFX's, pinned in the pom, not the JDK's, and a change fails here by name
    private void turned(int notches) {
        try {
            Object glass = field(robot, Robot.class, "peer");
            com.sun.glass.ui.Window w = (com.sun.glass.ui.Window) field(glass, glass.getClass(), "activeWindow");
            int x = (int) robot.getMouseX();
            int y = (int) robot.getMouseY();
            java.lang.reflect.Method notify = com.sun.glass.ui.View.class.getDeclaredMethod("notifyScroll", int.class, int.class, int.class,
                    int.class, double.class, double.class, int.class, int.class, int.class, int.class, int.class, double.class, double.class);
            notify.setAccessible(true);
            for (int i = 0; i < Math.abs(notches); i++) {
                notify.invoke(w.getView(), x - w.getX(), y - w.getY(), x, y, 0.0, notches > 0 ? -1.0 : 1.0, 0, 0, 0, 0, 0, 40.0, 40.0);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the headless platform changed: a wheel can't be turned where the pointer is", e);
        }
    }

    @SuppressWarnings("PMD.AvoidAccessibilityAlteration") // held's way into the headless robot
    private static Object field(Object of, Class<?> in, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = in.getDeclaredField(name);
        f.setAccessible(true);
        return Present.of(f.get(of));
    }

    @SuppressWarnings("PMD.AvoidAccessibilityAlteration") // held's way into the headless robot
    private static void set(Object of, String name, double value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = of.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.setDouble(of, value);
    }

    /**
     * {@code r} on the UI thread, as the platform delivers a hand's input: what a handler throws there is kept for
     * {@link #noErrors} (the test goes on, as the window would), never thrown into the test's step.
     */
    private void act(Runnable r) throws InterruptedException {
        FxWait.onFx(() -> {
            try {
                r.run();
            } catch (RuntimeException | AssertionError e) { // JavaFX's own asserts under -ea, or a handler's throw
                failures.add(e);
            }
        });
    }

    /**
     * What was thrown on the UI thread so far, forgotten: for a step a test knows throws there (the headless platform
     * has no file chooser), which it checks is that throw and nothing else.
     */
    public List<Throwable> takeErrors() throws InterruptedException {
        FxWait.settled();
        List<Throwable> out = List.copyOf(failures);
        failures.clear();
        return out;
    }

    /** The pointer to {@code x, y} of the screen. */
    public void moveTo(double x, double y) throws InterruptedException {
        act(() -> robot.mouseMove(x, y));
        FxWait.settled();
    }

    /** The pointer onto {@code w}'s middle: a person going to what opened. */
    public void onto(Window w) throws InterruptedException {
        moveTo(FxWait.fx(() -> w.getX() + w.getWidth() / 2), FxWait.fx(() -> w.getY() + w.getHeight() / 2));
    }

    /**
     * The pointer away from {@code n}: first to the corner of its window farthest from it (out of its row, its bar, its
     * card), then off the window altogether, to a corner of the screen the window doesn't cover.
     */
    public void leave(Node n) throws InterruptedException {
        leave(FxWait.fx(() -> n.getScene().getWindow()), FxWait.fx(() -> middle(n)));
    }

    /** The pointer away from {@code at} in {@code w}: its farthest corner, then off it, as {@link #leave(Node)} goes. */
    private void leave(Window w, Point2D at) throws InterruptedException {
        Point2D far = FxWait.fx(() -> {
            Point2D best = at;
            for (double x : new double[] {w.getX() + 2, w.getX() + w.getWidth() - 3}) {
                for (double y : new double[] {w.getY() + 2, w.getY() + w.getHeight() - 3}) {
                    if (at.distance(x, y) > at.distance(best)) best = new Point2D(x, y);
                }
            }
            return best;
        });
        moveTo(far.getX(), far.getY());
        Point2D off = FxWait.fx(() -> offWindow(w));
        if (off != null) moveTo(off.getX(), off.getY());
    }

    /** A corner of the headless screen (1000×1000) outside {@code w}, if one is. */
    private static @Nullable Point2D offWindow(Window w) {
        for (Point2D p : List.of(new Point2D(2, 2), new Point2D(997, 2), new Point2D(2, 997), new Point2D(997, 997))) {
            boolean inside = p.getX() >= w.getX() && p.getX() < w.getX() + w.getWidth() && p.getY() >= w.getY() && p.getY() < w.getY() + w.getHeight();
            if (!inside) return p;
        }
        return null;
    }

    /** Keys pressed together, in order, then let go the other way round, as fingers do: to whatever has the keyboard. */
    public void keys(KeyCode... chord) throws InterruptedException {
        act(() -> {
            for (KeyCode k : chord) robot.keyPress(k);
            for (int i = chord.length - 1; i >= 0; i--) robot.keyRelease(chord[i]);
        });
        FxWait.settled();
    }

    /** {@code key} pressed down and kept there, until {@link #up}: what else happens while it's held is the test's. */
    public void down(KeyCode key) throws InterruptedException {
        act(() -> robot.keyPress(key));
        FxWait.settled();
    }

    /** {@code key}, held by {@link #down}, let go: to whatever has the keyboard now. */
    public void up(KeyCode key) throws InterruptedException {
        act(() -> robot.keyRelease(key));
        FxWait.settled();
    }

    /** {@code key} held down: pressed, its press repeated {@code repeats} times as a held key does, then let go. */
    public void hold(KeyCode key, int repeats) throws InterruptedException {
        act(() -> {
            for (int i = 0; i <= repeats; i++) robot.keyPress(key);
            robot.keyRelease(key);
        });
        FxWait.settled();
    }

    /**
     * The shortcut key with {@code more}: ⌘ on a Mac, Ctrl elsewhere, the one key alone (with both, Linux's Ctrl+F has
     * a Meta it doesn't take). The headless robot's ⌘ is {@code COMMAND}: its {@code META} sets no modifier at all.
     */
    public void shortcut(KeyCode... more) throws InterruptedException {
        List<KeyCode> chord = new ArrayList<>(List.of(app.unichat.support.Os.mac() ? KeyCode.COMMAND : KeyCode.CONTROL));
        chord.addAll(List.of(more));
        keys(chord.toArray(KeyCode[]::new));
    }

    /** {@code text} typed key by key (letters, digits and spaces). */
    public void type(String text) throws InterruptedException {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            KeyCode k = c == ' ' ? KeyCode.SPACE : KeyCode.getKeyCode(String.valueOf(Character.toUpperCase(c)));
            if (k == null) throw new IllegalArgumentException("no key for " + c);
            if (Character.isUpperCase(c)) keys(KeyCode.SHIFT, k);
            else keys(k);
        }
    }

    /** Tab until {@code n} has the keyboard, as a person reaches it without the mouse; fails when a whole round never does. */
    public void tabTo(Node n) throws InterruptedException {
        int most = FxWait.fx(() -> n.getScene().getRoot().lookupAll("*").size());
        for (int i = 0; i <= most; i++) {
            if (FxWait.fx(() -> n.getScene().getFocusOwner() == n)) return;
            keys(KeyCode.TAB);
        }
        fail("Tab never reaches " + n + "; the keyboard went round to " + FxWait.fx(() -> n.getScene().getFocusOwner()));
    }

    /**
     * Presses {@code control} and waits for what it opens, which it owns: a menu, a popup, a picker. The windows showing
     * before are kept, to check the window is back as it was once it's {@link Opened#dismiss dismissed}.
     */
    public Opened opens(Node control) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        press(control);
        return opened(control, before);
    }

    /** The same through a right-click: a context menu. */
    public Opened opensByRightPress(Node control) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        rightPress(control);
        return opened(control, before);
    }

    /**
     * The same through a right-click on {@code control}, for a menu shown over {@code owner} instead (a tile's library menu
     * is the window's root's, so it takes the window's styles).
     */
    public Opened opensByRightPress(Node control, Node owner) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        rightPress(control);
        return opened(owner, control, before);
    }

    /**
     * The same through a right-click on {@code control}, for a menu shown on its window at the pointer with no node under
     * it (a message's: its row may be drawn again while the menu is open): the one that window shows that wasn't before.
     */
    public Opened opensByRightPressOnItsWindow(Node control) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        Window window = FxWait.fx(() -> control.getScene().getWindow());
        rightPress(control);
        return openedOn(window, control, before);
    }

    /** The same through keys, for a menu shown on {@code inWindow}'s window with no node under it. */
    public Opened opensByKeysOnItsWindow(Node inWindow, KeyCode... chord) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        Window window = FxWait.fx(() -> inWindow.getScene().getWindow());
        keys(chord);
        return openedOn(window, inWindow, before);
    }

    private Opened openedOn(Window window, Node from, List<Window> before) throws InterruptedException {
        FxWait.until("a menu opens on the window of " + from, () -> shownOn(window, before) != null);
        return new Opened(from, Present.of(FxWait.<@Nullable PopupWindow, RuntimeException>fx(() -> shownOn(window, before))), before);
    }

    private static @Nullable PopupWindow shownOn(Window window, List<Window> before) {
        for (Window w : Window.getWindows()) {
            if (w instanceof PopupWindow p && !(w instanceof Tooltip) && p.isShowing() && !before.contains(p) && p.getOwnerNode() == null
                    && p.getOwnerWindow() == window) return p;
        }
        return null;
    }

    /** The same through keys, with the keyboard on {@code owner} (the menu key, Enter on a row). */
    public Opened opensByKeys(Node owner, KeyCode... chord) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        keys(chord);
        return opened(owner, before);
    }

    /**
     * What {@code owner} has open now, opened some other way (from inside another popup that made way for it): once it's
     * dismissed, the windows showing now but it are showing again.
     */
    public Opened openFrom(Node owner) throws InterruptedException {
        FxWait.until("something opens from " + owner, () -> popupOf(owner) != null);
        PopupWindow p = Present.of(FxWait.<@Nullable PopupWindow, RuntimeException>fx(() -> popupOf(owner)));
        return new Opened(owner, p, FxWait.fx(() -> showing().stream().filter(x -> x != p).toList()));
    }

    private Opened opened(Node owner, List<Window> before) throws InterruptedException {
        return opened(owner, owner, before);
    }

    /** What {@code owner} opened, which {@code from} was pressed for (the pointer leaves {@code from}). */
    private Opened opened(Node owner, Node from, List<Window> before) throws InterruptedException {
        FxWait.until("something opens from " + owner + ", or it leaves its window", () -> openedBy(owner, before) != null || offScreen(owner));
        if (FxWait.fx(() -> openedBy(owner, before)) == null) {
            FxWait.settled(); // a row drawn again as its menu opens: the menu may come a pulse after
            if (FxWait.fx(() -> openedBy(owner, before)) == null) {
                throw new AssertionError(owner + " left its window before anything opened from it: what showed it was drawn again or taken down, or its window closed");
            }
        }
        return new Opened(from, Present.of(FxWait.<@Nullable PopupWindow, RuntimeException>fx(() -> openedBy(owner, before))), before);
    }

    /** {@code n} is in no window that shows: taken out of its scene, or its window closed. */
    private static boolean offScreen(Node n) {
        javafx.scene.Scene s = n.getScene();
        Window w = s == null ? null : s.getWindow();
        return w == null || !w.isShowing();
    }

    /**
     * What {@code owner} opened: a popup it owns, else the one popup that wasn't showing {@code before} (a row's menu is
     * anchored to its list, which outlives the row: it's still what pressing the row opened).
     */
    private static @Nullable PopupWindow openedBy(Node owner, List<Window> before) {
        PopupWindow own = popupOf(owner);
        if (own != null) return own;
        for (Window w : Window.getWindows()) {
            if (w instanceof PopupWindow p && !(w instanceof Tooltip) && p.isShowing() && !before.contains(w)) return p;
        }
        return null;
    }

    /**
     * The menu key, as the system delivers it: a context menu asked for from the keyboard, to what has the keyboard. The
     * headless platform's robot sends none for any key (Windows sends it for the menu key, macOS and Linux for Shift+F10),
     * so it's delivered here as the platform would, to the scene's focus owner.
     */
    public void menuKey(Node inScene) throws InterruptedException {
        // The key goes where the keyboard is: a test that means it for one control fails here, not on another's menu.
        @Nullable String elsewhere = FxWait.fx(() -> {
            javafx.scene.Scene scene = inScene.getScene();
            Node owner = scene.getFocusOwner();
            for (Node n = owner; n != null; n = n.getParent()) if (n == inScene) return null;
            return owner == null && inScene == scene.getRoot() ? null : String.valueOf(owner);
        });
        if (elsewhere != null) fail("the menu key would go to " + elsewhere + ", not to " + inScene);
        act(() -> {
            javafx.scene.Scene scene = inScene.getScene();
            Node target = scene.getFocusOwner() != null ? scene.getFocusOwner() : scene.getRoot();
            Bounds b = target.localToScreen(target.getBoundsInLocal());
            var asked = new javafx.scene.input.ContextMenuEvent(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    b.getWidth() / 2, b.getHeight() / 2, b.getCenterX(), b.getCenterY(), true, null);
            javafx.event.Event.fireEvent(target, asked); // lesson-ok: press-test-fire (no robot sends the menu key)
        });
        FxWait.settled();
    }

    /** The menu key on {@code focused}, and what it opens. */
    public Opened opensByMenuKey(Node focused) throws InterruptedException {
        List<Window> before = FxWait.fx(Person::showing);
        menuKey(focused);
        return opened(focused, before);
    }

    /**
     * What {@code owner}, or a node inside it, has open, if anything: its own context menu too, which JavaFX shows with
     * no owner node (a tooltip isn't something it opened).
     */
    public static @Nullable PopupWindow popupOf(Node owner) {
        for (Window w : Window.getWindows()) {
            if (!(w instanceof PopupWindow p) || w instanceof Tooltip || !p.isShowing()) continue;
            if (owner instanceof Control c && c.getContextMenu() == p) return p; // shown by its control with no owner node
            for (Node n = p.getOwnerNode(); n != null; n = n.getParent()) if (n == owner) return p;
        }
        return null;
    }

    /** What a person sees open: every window showing but tooltips. */
    private static List<Window> showing() {
        return Window.getWindows().stream().filter(w -> w.isShowing() && !(w instanceof Tooltip)).toList();
    }

    /** Something a control opened, followed the way a person deals with it. */
    public final class Opened {
        public final PopupWindow popup;
        private final Node owner;
        private final List<Window> before;

        Opened(Node owner, PopupWindow popup, List<Window> before) {
            this.owner = owner;
            this.popup = popup;
            this.before = before;
        }

        /**
         * The pointer leaves what opened it (its row, its bar, the window) and goes onto it: it stays open all the way, as
         * a person needs it to use it (the hover bar's "⋯" closed at once on Windows).
         */
        public Opened staysWhilePointerLeaves() throws InterruptedException {
            // What opened it may be drawn again meanwhile (a row the list redrew): then the pointer leaves from the
            // window it was in, which the popup still belongs to.
            if (FxWait.fx(() -> owner.getScene() == null)) leave(FxWait.fx(this::window), FxWait.fx(() -> new Point2D(popup.getX(), popup.getY())));
            else leave(owner);
            assertTrue(FxWait.fx(popup::isShowing), "it closed as the pointer left " + owner);
            onto(popup);
            assertTrue(FxWait.fx(popup::isShowing), "it closed as the pointer went onto it");
            return this;
        }

        /** The window (not a popup) it belongs to. */
        private Window window() {
            Window w = popup;
            while (w instanceof PopupWindow p && p.getOwnerWindow() != null) w = p.getOwnerWindow();
            return w;
        }

        /** Esc closes it, and the window is back as it was: the same windows showing as before it opened. */
        public void dismiss() throws InterruptedException {
            // A submenu the pointer opened on its way onto it closes first: Esc again, as a person presses it.
            int open = FxWait.fx(() -> showing().size() - before.size());
            for (int i = 0; i < open && FxWait.fx(popup::isShowing); i++) keys(KeyCode.ESCAPE);
            if (FxWait.fx(popup::isShowing)) fail("Esc didn't close it; open: " + FxWait.fx(Person::showing));
            closed();
        }

        /** A press outside it, on {@code elsewhere}, closes it, and the window is back as it was. */
        public void dismissByPressing(Node elsewhere) throws InterruptedException {
            press(elsewhere);
            closed();
        }

        /** It's gone (it closed by itself, as a chosen item closes its menu), and the window is back as it was. */
        public void closed() throws InterruptedException {
            FxWait.until("it closes", () -> !popup.isShowing());
            assertEquals(before, FxWait.fx(Person::showing), "the window is back as it was before it opened");
        }

        /** Its item {@code text} (a menu's), pressed with the pointer: the menu closes as a click closes it. */
        public void choose(String text) throws InterruptedException {
            press(item(text));
        }

        /** Its item {@code text}'s node, as drawn. */
        public Node item(String text) throws InterruptedException {
            @Nullable Node item = FxWait.<@Nullable Node, RuntimeException>fx(() -> {
                for (Node n : popup.getScene().getRoot().lookupAll(".menu-item")) {
                    if (n.getProperties().get(MenuItem.class) instanceof MenuItem mi && text.equals(mi.getText())) return n;
                }
                return null;
            });
            if (item == null) throw new AssertionError("no item \"" + text + "\" in " + FxWait.fx(this::texts));
            return item;
        }

        /** Its submenu {@code text}, opened as a person does, the pointer resting on it: closed with it. */
        public Opened submenu(String text) throws InterruptedException {
            Node item = item(text);
            List<Window> open = FxWait.fx(Person::showing);
            hover(item);
            FxWait.until("the submenu " + text + " opens", () -> openedBy(item, open) != null);
            return new Opened(item, Present.of(FxWait.<@Nullable PopupWindow, RuntimeException>fx(() -> openedBy(item, open))), before);
        }

        /** The texts of its items, if it's a menu. */
        public List<String> texts() {
            List<String> out = new ArrayList<>();
            for (Node n : popup.getScene().getRoot().lookupAll(".menu-item")) {
                if (n.getProperties().get(MenuItem.class) instanceof MenuItem mi && mi.getText() != null) out.add(mi.getText());
            }
            return out;
        }
    }

    /** What a screen reader says for {@code n}: its accessible text, else its own text, else its tooltip's; never blank. */
    public static void accessible(Node n) throws InterruptedException {
        String said = FxWait.fx(() -> {
            if (n.getAccessibleText() != null && !n.getAccessibleText().isBlank()) return n.getAccessibleText();
            if (n instanceof Labeled l && l.getText() != null && !l.getText().isBlank()) return l.getText();
            if (n instanceof Control c && c.getTooltip() != null) return c.getTooltip().getText();
            return "";
        });
        assertFalse(said == null || said.isBlank(), "a screen reader says nothing for " + n);
    }

    /** {@code n} can have the keyboard (Tab reaches it), and says what it is: the accessibility rule for every control. */
    public static void reachable(Node n) throws InterruptedException {
        assertTrue(FxWait.fx(n::isFocusTraversable), "Tab never stops on " + n);
        accessible(n);
    }

    /** Fails with what was thrown on the UI thread since this person started. */
    public void noErrors() throws InterruptedException {
        FxWait.settled();
        if (!failures.isEmpty()) fail("errors on the UI thread: " + failures, failures.getFirst());
    }

    /** Gives the UI thread its handler back, and fails on what was thrown while this person acted. */
    public void close() throws InterruptedException {
        FxWait.settled();
        FxWait.onFx(() -> {
            OPEN.remove(this);
            if (OPEN.isEmpty()) Thread.currentThread().setUncaughtExceptionHandler(BEFORE.get());
        });
        if (!failures.isEmpty()) fail("errors on the UI thread: " + failures, failures.getFirst());
    }

    private static Point2D middle(Node n) {
        Bounds b = n.localToScreen(n.getBoundsInLocal());
        if (b == null) throw new AssertionError("not on screen: " + n);
        return new Point2D(b.getCenterX(), b.getCenterY());
    }
}

package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListCell;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * What a message's hover bar opens (its menu, the quick reactions, the picker to react with) stays open while the pointer is
 * away from the row: a popup closes when the node it's anchored to stops showing, and the bar hid as the pointer left.
 * The pointer is JavaFX's own robot on the headless platform (its screen, never the person's).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class HoverBarPopupsUiTest {
    /** Away from every row: outside the window, which starts 100 down. */
    private static final double AWAY = 20;

    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    private @Nullable MockChatService svc;
    private @Nullable Stage stage;
    private @Nullable MainView view;
    private @Nullable Robot robot;
    private Thread.@Nullable UncaughtExceptionHandler was;
    /** While set, the core can't find the chat (a message gone while its row is still drawn): its menu is empty. */
    private final java.util.concurrent.atomic.AtomicBoolean forgotten = new java.util.concurrent.atomic.AtomicBoolean();

    @BeforeEach
    void start() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        MockChatService s = new MockChatService() {
            @Override public app.unichat.model.@Nullable Chat chat(String id) {
                return forgotten.get() ? null : super.chat(id);
            }
        };
        s.noAutoReplies();
        svc = s;
        CountDownLatch open = new CountDownLatch(1);
        FxWait.onFx(() -> {
            was = Thread.currentThread().getUncaughtExceptionHandler();
            Thread.currentThread().setUncaughtExceptionHandler((t, e) -> failures.add(e));
            Stage st = new Stage();
            st.setOpacity(0);
            MainView v = new MainView(s, st, () -> { }, url -> { });
            st.setScene(new Scene(v, 1000, 700));
            st.setY(100);
            st.show();
            v.openChatId("!family:demo", open::countDown);
            stage = st;
            view = v;
            robot = new Robot(); // one: each robot has a pointer of its own
        });
        open.await(); // the chat the window's before anything is done in it
        FxWait.settled();
        Message m = secondNewest();
        FxWait.onFx(() -> {
            javafx.scene.control.ListView<?> list = (javafx.scene.control.ListView<?>) Present.of(view).lookup(".timeline");
            for (int i = 0; i < list.getItems().size(); i++) {
                if (list.getItems().get(i) instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(m.id())) list.scrollTo(i);
            }
        });
        FxWait.until("the second newest's row is drawn", () -> cell(m) != null);
        FxWait.settled();
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            for (Window w : List.copyOf(Window.getWindows())) if (w instanceof PopupWindow p) p.hide();
            Present.of(view).dispose();
            Present.of(stage).close();
            Thread.currentThread().setUncaughtExceptionHandler(was);
        });
        Present.of(svc).stop();
        // The reaction one test puts on counts towards the quick ones: none left for the next test.
        java.nio.file.Files.deleteIfExists(app.unichat.settings.Settings.dataDir().resolve("media-library.json"));
        app.unichat.service.picks.Libraries.forget();
    }

    @Test
    void theMenuStaysOpenWhileThePointerGoesToItAndTheBarGoesWithIt() throws Exception {
        Message m = secondNewest();
        Node more = more(m);
        click(more);
        PopupWindow menu = FxWait.fx(() -> popupOf(more));
        moveTo(menu); // on its way the pointer leaves the row
        assertTrue(FxWait.fx(menu::isShowing), "the menu stays while the pointer is on it");
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "and so does the bar it's anchored to");
        FxWait.onFx(menu::hide);
        FxWait.settled();
        assertFalse(FxWait.fx(() -> bar(m).isVisible()), "closed with the pointer off the row: the bar goes");
        noErrors();
    }

    /**
     * On Windows the pointer leaves the window as the popup opens, before {@code show} returns: the bar hid in the middle of it,
     * so the menu closed at once ("opens nothing") and JavaFX threw on the UI thread (a popup hidden while it was being shown).
     */
    @Test
    void aMenuOpeningAsThePointerLeavesTheWindowOpensAndThrowsNothing() throws Exception {
        Message m = secondNewest();
        Node more = more(m);
        Robot r = Present.of(robot);
        moveOnto(more);
        boolean[] leaving = {false};
        ListChangeListener<Window> leave = c -> {
            while (c.next()) if (c.wasAdded() && leaving[0]) r.mouseMove(AWAY, AWAY);
        };
        FxWait.onFx(() -> Window.getWindows().addListener(leave));
        try {
            Throwable thrown = FxWait.fx(() -> {
                leaving[0] = true;
                try {
                    r.mouseClick(MouseButton.PRIMARY);
                    return null;
                } catch (RuntimeException | AssertionError e) { // JavaFX's own assert under -ea; without it, an NPE
                    return e;
                } finally {
                    leaving[0] = false;
                }
            });
            if (thrown != null) failures.add(thrown);
            FxWait.settled();
        } finally {
            FxWait.onFx(() -> Window.getWindows().removeListener(leave));
        }
        noErrors();
        assertTrue(FxWait.fx(() -> popupOf(more).isShowing()), "the menu opened and stays");
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "with its bar");
    }

    /** One popup from a bar at a time: the reactions asked for with its menu open take the menu's place. */
    @Test
    void anotherPopupFromTheBarTakesTheOpenOnesPlace() throws Exception {
        Message m = secondNewest();
        Node more = more(m);
        click(more);
        PopupWindow menu = FxWait.fx(() -> popupOf(more));
        FxWait.onFx(() -> ((Button) react(m)).fire()); // a click inside the menu's window would only close it
        FxWait.settled();
        assertFalse(FxWait.fx(menu::isShowing), "the menu made way");
        assertTrue(FxWait.fx(() -> popupOf(react(m)).isShowing()), "for the quick reactions");
        assertEquals(1, FxWait.fx(() -> barPopups(m).size()), "one popup: " + FxWait.fx(() -> barPopups(m)));
        moveTo(AWAY, AWAY);
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "the bar stays for the one open");
        noErrors();
    }

    /** A menu with nothing in it never opens (a message the core no longer finds): the bar goes with the pointer still. */
    @Test
    void aMenuThatDoesntOpenLeavesNoBarBehind() throws Exception {
        Message m = secondNewest();
        Node more = more(m);
        moveOnto(more);
        FxWait.onFx(() -> {
            forgotten.set(true);
            try {
                Present.of(robot).mouseClick(MouseButton.PRIMARY);
            } finally {
                forgotten.set(false);
            }
        });
        FxWait.settled();
        assertTrue(FxWait.fx(() -> barPopups(m).isEmpty()), "nothing opened: " + FxWait.fx(() -> barPopups(m)));
        moveTo(AWAY, AWAY);
        assertFalse(FxWait.fx(() -> bar(m).isVisible()), "the pointer gone, the bar goes");
        noErrors();
    }

    /** The same from a right-click on the bubble: a menu with nothing in it isn't shown on the window either. */
    @Test
    void aBubblesMenuThatHasNothingInItDoesntOpen() throws Exception {
        Message m = secondNewest();
        Bounds at = FxWait.fx(() -> { // found and measured in one turn: a row drawn again since has no place on screen
            Node bubble = bubble(m);
            return bubble.localToScreen(bubble.getBoundsInLocal());
        });
        moveTo(at.getCenterX(), at.getCenterY());
        FxWait.onFx(() -> {
            forgotten.set(true);
            try {
                Present.of(robot).mouseClick(MouseButton.SECONDARY);
            } finally {
                forgotten.set(false);
            }
        });
        FxWait.settled();
        // Found again: a bubble drawn again since has no window, and "none opened from it" would hold for nothing.
        assertTrue(FxWait.fx(() -> popups(bubble(m)).isEmpty()), "nothing opened: " + FxWait.fx(() -> popups(bubble(m))));
        noErrors();
    }

    /** The row drawn again under its open menu (a reaction arrives): the menu stays, the new row hovers as ever. */
    @Test
    void aRowDrawnAgainUnderItsMenuThrowsNothingAndItsBarFollowsThePointer() throws Exception {
        Message m = secondNewest();
        Node more = more(m);
        click(more);
        PopupWindow menu = FxWait.fx(() -> popupOf(more));
        ThreadPane thread = FxWait.fx(() -> Present.of(find(Present.of(view))));
        FxWait.fx(() -> thread.actions().react(m, "🔥")).get(); // the core has it: the row is drawn again
        FxWait.until("the row is drawn again", () -> bar(m).getChildrenUnmodifiable().getLast() != more);
        FxWait.settled();
        assertTrue(FxWait.fx(menu::isShowing), "the menu is on the window, not on the old row: it stays");
        FxWait.onFx(menu::hide);
        FxWait.settled();
        moveOnto(more(m));
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "the new row's bar shows on hover");
        moveTo(AWAY, AWAY);
        assertFalse(FxWait.fx(() -> bar(m).isVisible()), "and goes with the pointer");
        noErrors();
    }

    @Test
    void theQuickReactionsStayOpenWhileThePointerGoesToThem() throws Exception {
        Message m = secondNewest();
        PopupWindow quick = quickReactions(m);
        moveTo(quick);
        assertTrue(FxWait.fx(quick::isShowing), "the quick reactions stay while the pointer is on them");
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "and so does the bar");
        FxWait.onFx(quick::hide);
        FxWait.settled();
        assertFalse(FxWait.fx(() -> bar(m).isVisible()), "closed with the pointer off the row: the bar goes");
        noErrors();
    }

    /** "+" among the quick reactions, clicked there (off the row): the picker takes their place, and stays, ready to search. */
    @Test
    void thePickerToReactWithStaysOpenWhileThePointerGoesToIt() throws Exception {
        Message m = secondNewest();
        Popup quick = quickReactions(m);
        click(FxWait.fx(() -> plus(quick)));
        assertFalse(FxWait.fx(quick::isShowing), "the quick reactions made way for the picker");
        PopupWindow picker = FxWait.fx(() -> popupOf(react(m)));
        assertTrue(FxWait.fx(() -> picker.getScene().getFocusOwner() instanceof javafx.scene.control.TextField), "its search ready to type in");
        moveTo(picker);
        assertTrue(FxWait.fx(picker::isShowing), "the picker stays while the pointer is on it");
        assertTrue(FxWait.fx(() -> bar(m).isVisible()), "and so does the bar");
        FxWait.onFx(picker::hide);
        FxWait.settled();
        assertFalse(FxWait.fx(() -> bar(m).isVisible()), "closed with the pointer off the row: the bar goes");
        noErrors();
    }

    /** Opens {@code m}'s quick reactions from its bar with a click, the pointer left on the button. */
    private Popup quickReactions(Message m) throws InterruptedException {
        Node react = FxWait.fx(() -> react(m));
        click(react);
        return (Popup) FxWait.fx(() -> popupOf(react));
    }

    /** The quick reactions' "+". */
    private static Node plus(Popup quick) {
        javafx.scene.Parent row = (javafx.scene.Parent) quick.getContent().getFirst();
        return row.getChildrenUnmodifiable().getLast();
    }

    private Message secondNewest() {
        List<Message> msgs = Present.of(svc).messages("!family:demo");
        return msgs.get(msgs.size() - 2);
    }

    /**
     * {@code m}'s "⋯", held by the tests across turns on purpose: a popup is looked up by the button it opened from
     * ({@link #popupOf}), and one test draws the row again under it to see the menu stay. Held so, a row drawn again
     * fails loudly (no place on screen, nothing open from it), never passes for nothing.
     */
    private Node more(Message m) throws InterruptedException {
        return FxWait.fx(() -> bar(m).getChildrenUnmodifiable().getLast());
    }

    /** {@code m}'s button to react, the bar's first. */
    private Node react(Message m) {
        return bar(m).getChildrenUnmodifiable().getFirst();
    }

    /** The pointer onto {@code n} (its row shows its bar), and a click there. */
    private void click(Node n) throws InterruptedException {
        moveOnto(n);
        FxWait.onFx(() -> Present.of(robot).mouseClick(MouseButton.PRIMARY));
        FxWait.settled();
    }

    private void moveOnto(Node n) throws InterruptedException {
        Bounds b = FxWait.fx(() -> n.localToScreen(n.getBoundsInLocal()));
        moveTo(b.getCenterX(), b.getCenterY());
    }

    /** The pointer onto {@code w}, from wherever it is, as a person goes to a popup. */
    private void moveTo(Window w) throws InterruptedException {
        moveTo(FxWait.fx(() -> w.getX() + w.getWidth() / 2), FxWait.fx(() -> w.getY() + w.getHeight() / 2));
    }

    private void moveTo(double x, double y) throws InterruptedException {
        FxWait.onFx(() -> Present.of(robot).mouseMove(x, y));
        FxWait.settled();
    }

    /** The popup open from {@code owner}, looked up by where it was shown (never "the one showing"). */
    private static PopupWindow popupOf(Node owner) {
        return popups(owner).stream().findFirst().orElseThrow(() -> new AssertionError("nothing open from " + owner));
    }

    /** What {@code m}'s bar has open. */
    private List<PopupWindow> barPopups(Message m) {
        return bar(m).getChildrenUnmodifiable().stream().flatMap(b -> popups(b).stream()).distinct().toList();
    }

    /**
     * What {@code owner} has open: a popup anchored to it, or a message menu, which is shown on the window with no node
     * under it (MessageActionsUi.showUnder) so a row drawn again leaves it open. One at a time here: a bar's popup closes
     * the one before.
     */
    private static List<PopupWindow> popups(Node owner) {
        return Window.getWindows().stream().filter(w -> w instanceof PopupWindow p && p.isShowing() && (p.getOwnerNode() == owner
                || (p.getOwnerNode() == null && owner.getScene() != null && p.getOwnerWindow() == owner.getScene().getWindow())))
                .map(w -> (PopupWindow) w).toList();
    }

    private void noErrors() throws InterruptedException {
        FxWait.settled(); // whatever the clicks set off has run
        if (!failures.isEmpty()) fail("errors on the UI thread: " + failures, failures.getFirst());
    }

    /** {@code m}'s hover bar. */
    private javafx.scene.Parent bar(Message m) {
        ListCell<?> c = cell(m);
        if (c == null) throw new AssertionError("no row for " + m.id());
        return (javafx.scene.Parent) Present.of(c.lookup(".hover-actions"));
    }

    /** {@code m}'s bubble as its row is drawn now. FX thread. */
    private Node bubble(Message m) {
        return Present.of(Present.of(cell(m)).lookup(".bubble"));
    }

    /** The cell drawing {@code m}, if one is. */
    private @Nullable ListCell<?> cell(Message m) {
        for (Node n : Present.of(view).lookupAll(".row-cell")) {
            if (n instanceof ListCell<?> c && c.getItem() instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(m.id())) return c;
        }
        return null;
    }

    private static @Nullable ThreadPane find(Node n) {
        if (n instanceof ThreadPane t) return t;
        if (n instanceof javafx.scene.Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            ThreadPane t = find(c);
            if (t != null) return t;
        }
        return null;
    }
}

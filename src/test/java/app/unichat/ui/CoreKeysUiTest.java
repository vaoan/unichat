package app.unichat.ui;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The timeline, the message box, picking messages and the list's following ask the core which key does what
 * ({@code Shortcuts.action}): with the core's keys moved ({@link MovedKeys}), the moved key does it and the old one
 * doesn't. Each used to read the key itself.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CoreKeysUiTest {
    private @Nullable TimelineWindow w;

    @BeforeAll
    static void toolkit() throws Exception { TimelineWindow.toolkit(); }

    @AfterEach
    void close() throws Exception { if (w != null) w.close(); }

    private TimelineWindow open() throws InterruptedException, java.util.concurrent.ExecutionException {
        TimelineWindow opened = TimelineWindow.open(3, "mensaje %d");
        w = opened;
        return opened;
    }

    /** {@code code} pressed on {@code target}, with the shortcut (⌘ or Ctrl) and Alt when asked. */
    private static void press(Node target, KeyCode code, boolean alt, boolean shortcut) throws InterruptedException {
        FxWait.onFx(() -> Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, shortcut && !MainView.MAC, alt,
                shortcut && MainView.MAC)));
        FxWait.settled();
    }

    private static void press(Node target, KeyCode code) throws InterruptedException {
        press(target, code, false, false);
    }

    /** The timeline has the focus, on {@code m}. */
    private static void onMessage(TimelineWindow t, Message m) throws InterruptedException {
        FxWait.until("it's listed", () -> t.cellOf(m) != null);
        FxWait.onFx(() -> {
            t.list().requestFocus();
            t.list().getSelectionModel().select(Present.of(t.cellOf(m)).getIndex());
        });
    }

    private static String banner(TimelineWindow t) throws InterruptedException {
        return FxWait.fx(() -> t.scene.getRoot().lookupAll(".banner-title").stream().filter(Node::isVisible)
                .map(n -> ((Label) n).getText()).findFirst().orElse(""));
    }

    @Test
    void aMessagesKeysAreTheCores() throws Exception {
        TimelineWindow t = open();
        Message last = t.newest();
        MovedKeys.use(Map.of("R", "Y", "Esc", "Q", "Enter", "M"));
        onMessage(t, last);
        press(t.list(), KeyCode.R);
        assertEquals("", banner(t), "R no longer replies");
        press(t.list(), KeyCode.Y);
        assertTrue(banner(t).startsWith("Respondiendo"), "the key the core names replies: " + banner(t));

        onMessage(t, last);
        press(t.list(), KeyCode.M);
        ContextMenu menu = FxWait.fx(() -> Window.getWindows().stream().filter(x -> x instanceof ContextMenu cm && cm.isShowing())
                .map(x -> (ContextMenu) x).findFirst().orElse(null));
        assertNotNull(menu, "the menu's key opens it");
        FxWait.onFx(menu::hide);

        onMessage(t, last);
        press(t.list(), KeyCode.Q);
        assertTrue(FxWait.fx(() -> t.scene.getFocusOwner() == t.input()), "the key back to the box");
    }

    @Test
    void theBoxsKeysAreTheCores() throws Exception {
        TimelineWindow t = open();
        MovedKeys.use(Map.of("Enter", "Shortcut+J", "Up", "Alt+Q", "Esc", "Shortcut+Q"));
        int before = t.svc.messages(TimelineWindow.CHAT).size();
        FxWait.onFx(() -> {
            t.input().requestFocus();
            t.input().setText("hola");
            t.input().end();
        });
        press(t.input(), KeyCode.ENTER);
        assertEquals(before, t.svc.messages(TimelineWindow.CHAT).size(), "Enter no longer sends");
        press(t.input(), KeyCode.J, false, true);
        FxWait.until("the moved key sent it", () -> t.svc.messages(TimelineWindow.CHAT).size() == before + 1);
        assertEquals("hola", t.newest().body().strip());

        FxWait.until("the box is empty", () -> t.input().getText().isEmpty());
        press(t.input(), KeyCode.UP);
        assertEquals("", FxWait.fx(() -> t.input().getText()), "↑ no longer edits the last");
        press(t.input(), KeyCode.Q, true, false);
        FxWait.until("the last text is being edited", () -> t.input().getText().strip().equals("hola"));
        assertTrue(banner(t).startsWith("Editando"), banner(t));
        press(t.input(), KeyCode.Q, false, true);
        FxWait.until("the edit is left", () -> banner(t).isEmpty());
    }

    @Test
    void pickingsKeysAreTheCores() throws Exception {
        TimelineWindow t = open();
        java.util.List<Message> mine = FxWait.fx(() -> t.svc.messages(TimelineWindow.CHAT).stream().filter(m -> m.body().startsWith("mensaje")).toList());
        FxWait.until("they're listed", () -> t.cellOf(mine.get(1)) != null && t.cellOf(mine.get(2)) != null);
        TimelineWindow.fire(t.menuItem(mine.get(2), "Eliminar varios…"));
        MovedKeys.use(Map.of("Space", "X", "Esc", "Q"));
        String count = FxWait.fx(() -> ((Label) t.scene.getRoot().lookup(".selection-count")).getText());
        onMessage(t, mine.get(1));
        press(t.list(), KeyCode.SPACE);
        assertEquals(count, FxWait.fx(() -> ((Label) t.scene.getRoot().lookup(".selection-count")).getText()), "Space no longer picks");
        press(t.list(), KeyCode.X);
        assertNotEquals(count, FxWait.fx(() -> ((Label) t.scene.getRoot().lookup(".selection-count")).getText()), "the moved key picks");
        Node chats = FxWait.fx(() -> t.scene.getRoot().lookup(".chat-cell"));
        FxWait.onFx(chats::requestFocus);
        type(t.scene, chats, "h");
        FxWait.until("a letter typed in the chat list while picking goes to the box, as it did (review)",
                () -> t.input().getText().endsWith("h"));
        FxWait.onFx(() -> {
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, "pegado"));
            chats.requestFocus();
        });
        press(chats, KeyCode.V, false, true);
        FxWait.until("⌘V in the chat list while picking pastes into the box, as it did (review)", () -> t.input().getText().endsWith("pegado"));
        FxWait.onFx(() -> t.list().requestFocus());
        press(t.list(), KeyCode.Q);
        FxWait.until("picking ended", () -> t.scene.getRoot().lookup(".selection-bar") == null);
    }

    /** As the system sends a letter: pressed with what it types, then typed, each to what has the focus then. */
    private static void type(Scene scene, Node first, String letter) throws InterruptedException {
        FxWait.onFx(() -> Event.fireEvent(first, new KeyEvent(KeyEvent.KEY_PRESSED, "", letter, KeyCode.getKeyCode(letter.toUpperCase(java.util.Locale.ROOT)),
                false, false, false, false)));
        FxWait.onFx(() -> Event.fireEvent(scene.getFocusOwner() == null ? first : scene.getFocusOwner(),
                new KeyEvent(KeyEvent.KEY_TYPED, letter, "", KeyCode.UNDEFINED, false, false, false, false)));
        FxWait.settled();
    }

    @Test
    void aKeyAMessageDoesntTakeIsLeftForWhatsAfter() throws Exception {
        app.unichat.model.RoomFeatures noReplies = app.unichat.model.RoomFeatures.parse(
                new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"reply\":0}"));
        TimelineWindow t = TimelineWindow.open(3, "mensaje %d", svc -> Present.of(svc.chat(TimelineWindow.CHAT)).setFeatures(noReplies));
        w = t;
        onMessage(t, t.newest());
        java.util.concurrent.atomic.AtomicBoolean passed = new java.util.concurrent.atomic.AtomicBoolean();
        FxWait.onFx(() -> t.list().addEventHandler(KeyEvent.KEY_PRESSED, e -> passed.set(true)));
        press(t.list(), KeyCode.R);
        assertEquals("", banner(t), "no replies in this network");
        assertTrue(passed.get(), "a key the message doesn't take isn't taken from what's after (review)");
    }

    @Test
    void aNewLineReplacesWhatsSelected() throws Exception {
        TimelineWindow t = open();
        app.unichat.api.Core.preferences().setSendOnEnter(false);
        // Asked afresh: the core tells of the change through the preferences it followed when first asked, and an
        // earlier test of the run may have used others (Core.use).
        MovedKeys.use(Map.of());
        try {
            FxWait.onFx(() -> {
                t.input().requestFocus();
                t.input().setText("hola mundo");
                t.input().selectRange(5, 10);
            });
            press(t.input(), KeyCode.ENTER);
            assertEquals("hola \n", FxWait.fx(() -> t.input().getText()), "Enter replaces what's selected, as in any box (review)");
        } finally {
            app.unichat.api.Core.preferences().setSendOnEnter(true);
        }
    }

    @Test
    void aSearchWithOnlySpacesHasText() throws Exception {
        assertTrue(FxWait.fx(() -> SearchFields.state(new javafx.scene.control.TextField("  ")).has(app.unichat.api.KeyState.Flag.HAS_TEXT)),
                "the same as the window says it: text is text (review)");
        assertFalse(FxWait.fx(() -> SearchFields.state(new javafx.scene.control.TextField("")).has(app.unichat.api.KeyState.Flag.HAS_TEXT)));
    }

    @Test
    void aKeyTowardsOlderMessagesIsTheCores() throws Exception {
        TimelineWindow t = TimelineWindow.open(30);
        w = t;
        MovedKeys.use(Map.of("PageUp", "X", "Home", "Shift+X", "Up", "Alt+X"));
        assertTrue(FxWait.fx(t::followingShown), "at the newest, it follows");
        FxWait.onFx(() -> t.list().requestFocus());
        press(t.list(), KeyCode.PAGE_UP); // the first goes to the top of what shows, the second up a page
        press(t.list(), KeyCode.PAGE_UP);
        assertTrue(FxWait.fx(t::followingShown), "Page Up is no longer a key towards older ones: the list keeps to the newest");
        assertFalse(FxWait.fx(() -> { // seen before the next layout, which follows again a list that didn't move
            t.list().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.X, false, false, false, false));
            return t.followingShown();
        }), "the core's key towards older ones stops following");
    }

    @Test
    void theHintsWriteTheCoresKeys() throws Exception {
        TimelineWindow.toolkit();
        MovedKeys.use(Map.of("Shortcut+E", "Shortcut+J", "Shortcut+C", "Shortcut+G", "R", "Y", "Space", "X"));
        MockChatService svc = new MockChatService();
        Stage[] stage = new Stage[1];
        Scene scene = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            MainView view = new MainView(svc, stage[0], () -> { }, url -> { });
            Scene sc = new Scene(view, 1000, 600);
            stage[0].setScene(sc);
            stage[0].show();
            return sc;
        });
        try {
            String archive = KeyNames.shown("Shortcut+J", Os.mac());
            assertTrue(FxWait.fx(() -> ((Label) scene.getRoot().lookup(".empty-hint")).getText()).contains(archive), "the empty chat's hint");
            FxWait.onFx(() -> ((MainView) scene.getRoot()).openChatId("!family:demo"));
            FxWait.until("the chat shows", () -> scene.getRoot().lookup(".timeline") != null);
            assertTrue(FxWait.fx(() -> scene.getRoot().lookupAll(".button").stream()
                    .anyMatch(n -> n instanceof Button b && I18n.t("thread.archive", archive).equals(b.getAccessibleText()))), "the archive button");
            String help = FxWait.fx(() -> scene.getRoot().lookup(".timeline").getAccessibleHelp());
            assertTrue(help.contains(KeyNames.shown("Shortcut+G", Os.mac())) && help.contains("Y "), help);
            assertTrue(help.contains("Enter" + I18n.t("keys.or") + "X"), "every key that opens the actions (review): " + help);
        } finally {
            svc.stop();
            FxWait.onFx(() -> {
                ((MainView) scene.getRoot()).dispose();
                stage[0].close();
                scene.setRoot(new javafx.scene.layout.Pane());
            });
        }
    }
}

package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.Commands;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.chats.ChatListPane;
import app.unichat.ui.settings.SettingsWindow;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * The window's keys, pressed on the keyboard as a person does (the robot's keys, as the core binds them in
 * {@code service/KeyMap}), each with what it does; and the commands that have no key of their own, chosen in ⌘K's bar
 * with the pointer.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowKeysPressUiTest {
    private @Nullable PersonWindow w;
    private final AtomicInteger loggedOut = new AtomicInteger();

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> { if (SettingsWindow.current() != null) Present.of(SettingsWindow.current()).close(); });
        if (w != null) w.close();
    }

    private PersonWindow open(MockChatService svc) throws InterruptedException {
        w = PersonWindow.open(svc, PersonWindow.FAMILY, loggedOut::incrementAndGet);
        return w;
    }

    private static WindowState.Place place(PersonWindow pw) throws InterruptedException {
        return Present.of(FxWait.fx(() -> pw.view.list().placeProperty().get()));
    }

    private static boolean overlay(PersonWindow pw, String selector) {
        Node o = pw.view.lookup(".overlay");
        return o != null && o.isVisible() && pw.view.lookup(".overlay " + selector) != null;
    }

    private static @Nullable Node focused(PersonWindow pw) {
        return pw.view.getScene().getFocusOwner();
    }

    private static boolean inList(@Nullable Node n) {
        return PersonWindow.within(n, ChatListPane.class::isInstance);
    }

    @Test
    @Covers({"key:COMMAND_BAR", "key:CLOSE", "key:NEW_CHAT", "key:SETTINGS"})
    void theKeysThatOpenSomethingOpenItAndEscClosesIt() throws Exception {
        PersonWindow pw = open(new MockChatService());
        pw.person.shortcut(KeyCode.K);
        FxWait.until("the command bar opens", () -> overlay(pw, ".command-bar"));
        pw.person.keys(KeyCode.ESCAPE);
        FxWait.until("Esc closes it", () -> !overlay(pw, ".command-bar"));
        pw.person.shortcut(KeyCode.N);
        FxWait.until("new chat opens", () -> overlay(pw, ".new-chat-pane"));
        pw.person.keys(KeyCode.ESCAPE);
        FxWait.until("Esc closes it", () -> !overlay(pw, ".new-chat-pane"));
        pw.person.shortcut(KeyCode.COMMA);
        FxWait.until("Ajustes opens", () -> SettingsWindow.current() != null && Present.of(SettingsWindow.current()).isShowing());
    }

    @Test
    @Covers({"key:FOCUS_SEARCH", "key:CLEAR_SEARCH", "SearchFields.java:addClear.search.clear"})
    void theSearchIsReachedByItsKeyEmptiedByEscAndByItsCross() throws Exception {
        PersonWindow pw = open(new MockChatService());
        pw.person.shortcut(KeyCode.F);
        FxWait.until("the search has the keyboard", () -> focused(pw) instanceof TextField t && t.getStyleClass().contains("search-field"));
        TextField search = (TextField) Present.of(FxWait.fx(() -> focused(pw)));
        pw.person.type("and");
        FxWait.until("the search is told", () -> "and".equals(place(pw).search()));
        pw.person.keys(KeyCode.ESCAPE);
        FxWait.until("Esc empties it", () -> search.getText().isEmpty() && place(pw).search().isEmpty());
        pw.person.type("fam");
        Node cross = pw.find("the search's cross", n -> n instanceof javafx.scene.control.Button b && I18n.t("search.clear").equals(b.getAccessibleText())
                && b.getParent() != null && b.getParent().lookup(".search-field") == search);
        Person.accessible(cross); // out of the Tab order on purpose: Esc empties the box
        pw.person.press(cross);
        FxWait.until("the cross empties it", () -> search.getText().isEmpty() && place(pw).search().isEmpty());
    }

    @Test
    @Covers({"key:PREVIOUS_CHAT", "key:NEXT_CHAT", "key:PREVIOUS_UNREAD", "key:NEXT_UNREAD", "key:TOGGLE_READ"})
    void theKeysThatGoAlongTheChatsOpenTheNextAndThePrevious() throws Exception {
        MockChatService svc = new MockChatService();
        PersonWindow pw = open(svc);
        String start = Present.of(pw.view.currentChatId());
        pw.person.keys(KeyCode.ALT, KeyCode.DOWN);
        FxWait.until("the next chat opens", () -> !start.equals(pw.view.currentChatId()));
        String next = Present.of(pw.view.currentChatId());
        pw.person.keys(KeyCode.ALT, KeyCode.UP);
        FxWait.until("the previous one opens again", () -> start.equals(pw.view.currentChatId()));
        pw.person.keys(KeyCode.ALT, KeyCode.SHIFT, KeyCode.DOWN);
        FxWait.until("an unread chat opens", () -> !start.equals(pw.view.currentChatId()));
        String unread = Present.of(pw.view.currentChatId());
        assertNotEquals(start, unread);
        String before = unreadBefore(pw, unread);
        pw.person.keys(KeyCode.ALT, KeyCode.SHIFT, KeyCode.UP);
        FxWait.until("the unread chat before it opens: " + before, () -> before.equals(pw.view.currentChatId()));
        Chat open = Present.of(svc.chat(Present.of(pw.view.currentChatId())));
        boolean was = open.isUnread();
        pw.person.shortcut(KeyCode.SHIFT, KeyCode.U);
        FxWait.until("read and unread swap", () -> open.isUnread() != was);
        assertNotEquals(next, start, "two chats");
    }

    /** The unread chat before {@code id} in the list as drawn, going round from the top to the end. */
    @SuppressWarnings("unchecked") // the chat list's items are the core's rows
    private static String unreadBefore(PersonWindow pw, String id) throws InterruptedException {
        javafx.scene.control.ListView<app.unichat.api.ChatList.Row> list =
                (javafx.scene.control.ListView<app.unichat.api.ChatList.Row>) pw.find(".chat-list");
        return FxWait.fx(() -> {
            List<app.unichat.api.ChatList.Row> rows = List.copyOf(list.getItems());
            int at = 0;
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).id().equals(id)) at = i;
            for (int step = 1; step < rows.size(); step++) {
                app.unichat.api.ChatList.Row r = rows.get(Math.floorMod(at - step, rows.size()));
                if (r.kind() == app.unichat.api.ChatList.Kind.CHAT && r.unread()) return r.id();
            }
            throw new AssertionError("no other unread chat in " + rows);
        });
    }

    @Test
    @Covers({"key:NEXT_ZONE", "key:PREVIOUS_ZONE"})
    void f6GoesFromTheListToTheChatAndShiftF6Back() throws Exception {
        PersonWindow pw = open(new MockChatService());
        pw.person.shortcut(KeyCode.F);
        FxWait.until("in the list's column", () -> inList(focused(pw)));
        pw.person.keys(KeyCode.F6);
        FxWait.until("out of the list's column", () -> !inList(focused(pw)) && focused(pw) != null);
        pw.person.keys(KeyCode.SHIFT, KeyCode.F6);
        FxWait.until("back in the list's column", () -> inList(focused(pw)));
    }

    @Test
    @Covers({"key:ZOOM_IN", "key:ZOOM_OUT", "key:ZOOM_RESET"})
    void theTextGrowsShrinksAndGoesBack() throws Exception {
        PersonWindow pw = open(new MockChatService());
        try {
            pw.person.shortcut(KeyCode.EQUALS);
            int bigger = textSize(pw, n -> n > 100);
            pw.person.shortcut(KeyCode.MINUS);
            textSize(pw, n -> n < bigger);
            pw.person.shortcut(KeyCode.MINUS);
            pw.person.shortcut(KeyCode.DIGIT0);
            assertEquals(100, textSize(pw, n -> n == 100));
        } finally {
            app.unichat.api.Core.preferences().setFontScale(1.0); // a test's zoom stays out of the next
        }
    }

    /** The size a "Text size" toast says after {@code prefix}; a toast whose size isn't a number fails the test. */
    private static int percent(String toast, String prefix) {
        try {
            return Integer.parseInt(toast.substring(prefix.length()).replace("%", "").strip());
        } catch (NumberFormatException e) {
            throw new AssertionError("a text size toast with no number: " + toast, e);
        }
    }

    /** The size the window's last "Text size" toast says, once it says one that {@code is}. */
    private static int textSize(PersonWindow pw, java.util.function.IntPredicate is) throws InterruptedException {
        String prefix = I18n.t("windowShortcuts.textSize", 0).replace("0 %", "");
        int[] got = {-1};
        FxWait.until("a text size the toast says", () -> pw.view.lookupAll(".toast").stream().anyMatch(n -> {
            if (!(n instanceof Label l) || !l.isVisible() || l.getText() == null || !l.getText().startsWith(prefix)) return false;
            int size = percent(l.getText(), prefix);
            got[0] = size;
            return is.test(size);
        }));
        return got[0];
    }

    @Test
    @Covers({"key:VIEW_INBOX", "key:VIEW_UNREAD", "key:VIEW_FAVORITES", "key:VIEW_LOW_PRIORITY"})
    void theNumberKeysShowTheirLists() throws Exception {
        PersonWindow pw = open(new MockChatService());
        List<KeyCode> digits = List.of(KeyCode.DIGIT2, KeyCode.DIGIT3, KeyCode.DIGIT4, KeyCode.DIGIT1);
        List<WindowState.View> views = List.of(WindowState.View.UNREAD, WindowState.View.FAVORITES, WindowState.View.LOW_PRIORITY, WindowState.View.INBOX);
        for (int i = 0; i < digits.size(); i++) {
            WindowState.View v = views.get(i);
            pw.person.shortcut(digits.get(i));
            FxWait.until(v + " shows", () -> place(pw).view() == v);
        }
    }

    /** A command of the core's bar, found by typing and pressed with the pointer. */
    private static void command(PersonWindow pw, String typed, String label) throws InterruptedException {
        pw.person.shortcut(KeyCode.K);
        FxWait.until("the command bar opens", () -> overlay(pw, ".command-bar"));
        pw.person.type(typed);
        Node row = pw.find("the command " + label, n -> n instanceof ListCell<?> c && c.getItem() instanceof Commands.Offer o
                && label.equals(o.label()) && pw.view.lookup(".command-list") != null);
        pw.person.press(row);
        FxWait.until("the bar closes", () -> !overlay(pw, ".command-bar"));
    }

    @Test
    @Covers({"chats/CommandBar.java:CommandBar.list.setOnMouseClicked", "key:VIEW_ARCHIVED", "key:FOLDERS"})
    void aCommandOrAChatPressedInTheBarRuns() throws Exception {
        PersonWindow pw = open(new MockChatService());
        command(pw, "archivados", I18n.t("main.cmd.archived"));
        FxWait.until("the archived show", () -> place(pw).view() == WindowState.View.ARCHIVED);
        command(pw, "carpetas", I18n.t("main.cmd.folders"));
        FxWait.until("the folders show", () -> place(pw).view() == WindowState.View.FOLDERS);
        String andres = Present.of(pw.svc.chat("!andres:demo")).title();
        command(pw, "andr", andres);
        FxWait.until("Andrés's chat opens", () -> "!andres:demo".equals(pw.view.currentChatId()));
    }

    @Test
    @Covers({"key:ACCOUNTS", "key:ADD_ACCOUNT", "key:LOG_OUT"})
    void theAccountsCommandsOpenAjustesOnThemAndLogOutLogsOut() throws Exception {
        PersonWindow pw = open(new MockChatService());
        command(pw, "cuentas", I18n.t("main.cmd.accounts"));
        FxWait.until("Ajustes on its accounts", () -> app.unichat.service.pages.Book.ACCOUNTS.equals(SettingsWindow.currentPage()));
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        FxWait.until("Ajustes closed", () -> SettingsWindow.current() == null || !Present.of(SettingsWindow.current()).isShowing());
        pw.person.press(pw.find(".chat-list")); // back in the main window
        command(pw, "agregar", I18n.t("main.cmd.addAccount"));
        FxWait.until("a sign-in starts in Ajustes", () -> SettingsWindow.signInPage() != null);
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        pw.person.press(pw.find(".chat-list"));
        command(pw, "cerrar", I18n.t("main.cmd.logout"));
        FxWait.until("logged out", () -> loggedOut.get() == 1);
        assertEquals(1, loggedOut.get());
    }
}

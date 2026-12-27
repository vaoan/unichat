package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.settings.SettingsWindow;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The main window's keys as the core gives them: where the keyboard is, said as the core names it; ⌘E's toast and ⌘V
 * from the list; the command bar's rows, hints and choices, the window's own commands among them.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowKeysUiTest {
    private static final String CHAT = "!family:demo";
    private final AtomicInteger loggedOut = new AtomicInteger();
    private MockChatService svc;
    private Stage stage;
    private MainView view;

    @BeforeEach
    void open() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        svc = new MockChatService();
        stage = FxWait.fx(() -> {
            Stage st = new Stage();
            st.setOpacity(0);
            MainView v = new MainView(svc, st, loggedOut::incrementAndGet, u -> { });
            Scene sc = new Scene(v, 1100, 700);
            Theme.register(sc);
            st.setScene(sc);
            st.show();
            v.openChatId(CHAT);
            return st;
        });
        view = (MainView) stage.getScene().getRoot();
        FxWait.until("the chat open", () -> view.thread().chat() != null);
        FxWait.settled();
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage w = SettingsWindow.current();
            if (w != null) w.close();
            view.dispose();
            stage.close();
        });
        svc.stop();
    }

    private KeyState focusAndAsk(Node n) throws InterruptedException {
        FxWait.onFx(n::requestFocus);
        return FxWait.fx(view.shortcuts::state);
    }

    private static void press(Node target, KeyCode code, String text, boolean shortcut) throws InterruptedException {
        boolean mac = app.unichat.support.Os.mac();
        FxWait.onFx(() -> Event.fireEvent(target,
                new KeyEvent(KeyEvent.KEY_PRESSED, text, text, code, false, shortcut && !mac, false, shortcut && mac)));
        FxWait.settled();
    }

    private <T extends Node> T find(String selector, Class<T> type) throws InterruptedException {
        return type.cast(Objects.requireNonNull(FxWait.fx(() -> view.lookup(selector)), selector));
    }

    @Test
    void whereTheKeyboardIsIsSaidAsTheCoreNamesIt() throws Exception {
        FxWait.onFx(() -> view.list().focusSearch());
        assertEquals(Zone.SEARCH, FxWait.fx(view.shortcuts::state).zone(), "a search box");
        TextArea box = find(".composer-input", TextArea.class);
        KeyState composer = focusAndAsk(box);
        assertEquals(Zone.COMPOSER, composer.zone());
        assertTrue(composer.has(Flag.CHAT_OPEN));
        assertFalse(composer.has(Flag.HAS_TEXT));
        Button send = FxWait.fx(() -> view.thread().composer().lookup(".composer-row").lookupAll(".button").stream()
                .filter(n -> n instanceof Button b && b.isVisible() && !b.isDisabled() && b.isFocusTraversable()).map(Button.class::cast).findFirst().orElseThrow());
        FxWait.settled();
        KeyState onButton = focusAndAsk(send);
        assertEquals(send, FxWait.fx(() -> view.getScene().getFocusOwner()), "the button has the focus");
        assertEquals(Zone.OTHER, onButton.zone(), "the message box's buttons are buttons");
        FxWait.onFx(() -> box.setText("hola"));
        FxWait.onFx(box::requestFocus);
        assertTrue(FxWait.fx(view.shortcuts::state).has(Flag.HAS_TEXT));
        FxWait.onFx(() -> view.thread().focusTimeline());
        assertEquals(Zone.TIMELINE, FxWait.fx(view.shortcuts::state).zone());
        FxWait.onFx(() -> view.list().focusList());
        assertEquals(Zone.LIST, FxWait.fx(view.shortcuts::state).zone());
        TextField plain = FxWait.fx(() -> {
            TextField f = new TextField();
            view.getChildren().add(f);
            return f;
        });
        assertEquals(Zone.TEXT, focusAndAsk(plain).zone(), "any other box");
        FxWait.onFx(() -> view.getChildren().remove(plain));
        assertFalse(FxWait.fx(view.shortcuts::state).has(Flag.REPLYING));
        List<Message> msgs = svc.messages(CHAT);
        FxWait.onFx(() -> view.thread().composer().reply(msgs.getLast()));
        FxWait.until("it replies (the core says the box's mode after its own calls)", () -> FxWait.fx(view.shortcuts::state).has(Flag.REPLYING));
    }

    @Test
    void archivingByKeyIsSaidInTheWindow() throws Exception {
        FxWait.onFx(() -> view.list().focusList());
        Node list = FxWait.fx(() -> view.getScene().getFocusOwner());
        press(list, KeyCode.E, "e", true);
        FxWait.until("the chat archived", () -> Present.of(svc.chat(CHAT)).archived());
        Label toast = find(".toast", Label.class);
        FxWait.until("the core's toast", () -> I18n.t("windowShortcuts.archived").equals(toast.getText()));
    }

    @Test
    void pastingFromTheListGoesToTheOpenChatsBox() throws Exception {
        FxWait.onFx(() -> {
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, "pegado"));
            view.list().focusList();
        });
        Node list = FxWait.fx(() -> view.getScene().getFocusOwner());
        press(list, KeyCode.V, "v", true);
        TextArea box = find(".composer-input", TextArea.class);
        assertEquals("pegado", FxWait.fx(box::getText));
        assertTrue(FxWait.fx(box::isFocused), "the box took the focus");
    }

    @Test
    void theCommandBarDrawsTheCoresOffersAndDoesWhatIsChosen() throws Exception {
        FxWait.onFx(view::showCommandBar);
        FxWait.settled();
        @SuppressWarnings("unchecked") // the command bar's list, found by its style class
        ListView<app.unichat.api.Commands.Offer> list = find(".command-list", ListView.class);
        app.unichat.api.Commands.Offer first = FxWait.fx(() -> list.getItems().getFirst());
        assertNotNull(first.chat(), "chats first");
        List<String> drawn = FxWait.fx(() -> list.lookupAll(".command-label").stream().map(n -> ((Label) n).getText()).toList());
        assertTrue(drawn.contains(Present.of(first.chat()).title()), "a chat row drawn from the offer: " + drawn);
        app.unichat.api.Commands.Offer other = FxWait.fx(() -> list.getItems().stream()
                .filter(o -> o.chatId() != null && !CHAT.equals(o.chatId())).findFirst().orElseThrow());
        FxWait.onFx(() -> list.getSelectionModel().select(other));
        TextField field = find(".command-field", TextField.class);
        press(field, KeyCode.ENTER, "\r", false);
        FxWait.until("the chat chosen open", () -> view.thread().chat() != null
                && Objects.equals(other.chatId(), Present.of(view.thread().chat()).id()));
        assertFalse(FxWait.fx(view::overlayOpen), "the bar closed");

        FxWait.onFx(view::showCommandBar);
        FxWait.settled();
        TextField again = find(".command-field", TextField.class);
        FxWait.onFx(() -> again.setText(I18n.t("main.cmd.newChat")));
        @SuppressWarnings("unchecked") // the command bar's list, found by its style class
        ListView<app.unichat.api.Commands.Offer> found = find(".command-list", ListView.class);
        FxWait.until("New chat offered with its keys", () -> found.lookupAll(".command-hint").stream()
                .anyMatch(n -> Shortcuts.keysOf(KeyAction.NEW_CHAT).equals(((Label) n).getText())));
        FxWait.onFx(view::hideOverlay);

        FxWait.onFx(() -> view.command(KeyAction.FOLDERS));
        FxWait.until("the folders", () -> view.list().foldersOpen());
        FxWait.onFx(() -> view.command(KeyAction.LOG_OUT));
        assertEquals(1, loggedOut.get());
        FxWait.onFx(() -> view.command(KeyAction.SETTINGS));
        assertNotNull(FxWait.fx(SettingsWindow::current), "Settings");
        FxWait.onFx(() -> view.command(KeyAction.ACCOUNTS));
        FxWait.until("the accounts page", () -> "accounts".equals(SettingsWindow.currentPage()));
        FxWait.onFx(() -> view.command(KeyAction.ADD_ACCOUNT));
        assertNotNull(FxWait.fx(SettingsWindow::signInPage), "adding one shows the networks");
    }
}

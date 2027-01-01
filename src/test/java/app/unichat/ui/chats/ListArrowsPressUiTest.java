package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Arrowing onto a chat opens it, in the inbox, in a folder and in a server's channels: the keyboard brought to the list
 * with F6 as a person does, then Down.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ListArrowsPressUiTest {
    private @Nullable PersonWindow w;

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow open(MockChatService svc) throws InterruptedException {
        PersonWindow pw = PersonWindow.open(svc, PersonWindow.FAMILY);
        w = pw;
        return pw;
    }

    /**
     * F6 to the list zone until the list {@code is} picks has the keyboard, then Down onto the first chat below (a server's
     * row on the way waits for Enter): that chat opens.
     */
    @SuppressWarnings("unchecked") // the lists' items are the core's rows
    private static void downOpensTheNext(PersonWindow pw, String what, Predicate<Node> is) throws InterruptedException {
        ListView<ChatList.Row> list = (ListView<ChatList.Row>) pw.find(what, n -> n instanceof ListView<?> && is.test(n));
        for (int zone = 0; zone < 5 && !FxWait.fx(list::isFocused); zone++) pw.person.keys(KeyCode.F6);
        within(pw, list, what + " has the keyboard, a row chosen to start from",
                () -> list.isFocused() && !list.getSelectionModel().isEmpty());
        FxWait.settled(); // what the list does as it takes the keyboard (a server's channels choose their start row) done
        int[] downs = {0};
        String expected = FxWait.fx(() -> {
            List<ChatList.Row> rows = List.copyOf(list.getItems());
            for (int i = Math.max(0, list.getSelectionModel().getSelectedIndex()) + 1; i < rows.size(); i++) {
                downs[0]++;
                if (rows.get(i).kind() == ChatList.Kind.CHAT) return rows.get(i).id();
            }
            throw new AssertionError("no chat below the one chosen in " + rows);
        });
        for (int i = 0; i < downs[0]; i++) pw.person.keys(KeyCode.DOWN);
        within(pw, list, "the chat below opens: " + expected, () -> expected.equals(pw.view.currentChatId()));
        FxWait.settled(); // the chat drawn, and whatever it does with the keyboard done
        assertTrue(FxWait.fx(list::isFocused), "the keyboard stays in the list, to arrow on: it went to "
                + FxWait.fx(() -> list.getScene().getFocusOwner()));
    }

    /**
     * Until {@code met}: while not yet, each look says where the keyboard is, what {@code list} has chosen and which chat
     * is open, so a wait that never ends says what it saw last.
     */
    private static void within(PersonWindow pw, ListView<ChatList.Row> list, String what, java.util.concurrent.Callable<Boolean> met) {
        FxWait.until(what, () -> {
            if (met.call()) return true;
            throw new IllegalStateException("the keyboard on " + pw.stage.getScene().getFocusOwner() + ", the list chose "
                    + list.getSelectionModel().getSelectedIndex() + " of " + list.getItems().stream().map(ChatList.Row::id).toList()
                    + ", open " + pw.view.currentChatId() + ", place " + pw.view.list().placeProperty().get());
        });
    }

    @Test
    @Covers("chats/ChatListPane.java:configureList.list.getSelectionModel")
    void downInTheInboxOpensTheChatBelow() throws Exception {
        downOpensTheNext(open(new MockChatService()), "the inbox", ListArrowsPressUiTest::inbox);
    }

    /** A person arrows through the chats: each Down opens the next, the keyboard staying in the list. */
    @Test
    void twoDownsInTheInboxOpenTwoChatsInTurn() throws Exception {
        PersonWindow pw = open(new MockChatService());
        downOpensTheNext(pw, "the inbox", ListArrowsPressUiTest::inbox);
        downOpensTheNext(pw, "the inbox", ListArrowsPressUiTest::inbox);
    }

    /** The demo, except chat {@code arriving} is unknown to the window until {@code known} is set (it hasn't arrived yet). */
    private static final class Late extends MockChatService {
        private final String arriving;
        volatile boolean known;

        Late(String arriving) { this.arriving = arriving; }

        @Override public app.unichat.model.@Nullable Chat chat(String id) {
            return id.equals(arriving) && !known ? null : super.chat(id);
        }
    }

    /**
     * A chat arrowed onto that the window couldn't draw yet, opened later another way (from outside, as a notification
     * does): the keyboard goes to its message box, the arrow long gone.
     */
    @Test
    void aChatArrowedOntoButNotDrawnTakesTheKeyboardWhenOpenedAnotherWay() throws Exception {
        PersonWindow first = open(new MockChatService());
        @SuppressWarnings("unchecked") // the inbox's items are the core's rows
        ListView<ChatList.Row> l = (ListView<ChatList.Row>) first.find("the inbox", n -> n instanceof ListView<?> && inbox(n));
        String below = FxWait.fx(() -> {
            List<ChatList.Row> rows = List.copyOf(l.getItems());
            for (int i = Math.max(0, l.getSelectionModel().getSelectedIndex()) + 1; i < rows.size(); i++) {
                if (rows.get(i).kind() == ChatList.Kind.CHAT) return rows.get(i).id();
            }
            throw new AssertionError("no chat below in " + rows);
        });
        first.close();
        w = null;
        Late svc = new Late(below);
        PersonWindow pw = open(svc);
        @SuppressWarnings("unchecked") // the inbox's items are the core's rows
        ListView<ChatList.Row> list = (ListView<ChatList.Row>) pw.find("the inbox", n -> n instanceof ListView<?> && inbox(n));
        for (int zone = 0; zone < 5 && !FxWait.fx(list::isFocused); zone++) pw.person.keys(KeyCode.F6);
        FxWait.until("the inbox has the keyboard", list::isFocused);
        String start = Present.of(pw.view.currentChatId());
        for (int down = 0; down < 10 && !FxWait.fx(() -> {
            ChatList.Row sel = list.getSelectionModel().getSelectedItem();
            return sel != null && sel.id().equals(below);
        }); down++) {
            pw.person.keys(KeyCode.DOWN);
        }
        FxWait.settled();
        assertEquals(start, pw.view.currentChatId(), "not drawn: the window doesn't have it yet");
        svc.known = true;
        FxWait.onFx(() -> pw.view.openChatId(below));
        FxWait.until("it opens from outside", () -> below.equals(pw.view.currentChatId()));
        FxWait.settled();
        assertTrue(FxWait.fx(() -> pw.view.lookup(".composer-input").isFocused()),
                "opened from outside, the keyboard in its message box, not " + FxWait.fx(() -> pw.stage.getScene().getFocusOwner()));
    }

    private static boolean inbox(Node n) {
        return n.getStyleClass().contains("chat-list") && !n.getStyleClass().contains("folder-chats") && !n.getStyleClass().contains("space-list");
    }

    /** In the folder "Trabajo" holding three chats, the window over {@code svc} open on the family's. */
    private PersonWindow inAFolder() throws InterruptedException {
        MockChatService svc = new MockChatService();
        String work = svc.createFolder("Trabajo");
        for (String id : List.of(PersonWindow.FAMILY, ChatRowPressUiTest.ANDRES, "!mom:demo")) {
            svc.folderActions().setInFolder(work, Present.of(svc.chat(id)), true);
        }
        PersonWindow pw = open(svc);
        pw.person.press(ChatsPress.rail(pw, I18n.t("rail.folders")));
        FxWait.until("the folders show", () -> ChatsPress.place(pw).view() == WindowState.View.FOLDERS);
        pw.person.press(ChatsPress.rowTitled(pw, ".folder-list", "Trabajo"));
        FxWait.until("inside the folder", () -> work.equals(ChatsPress.place(pw).folderId()));
        return pw;
    }

    /** Inside the demo's server, its channels showing. */
    private PersonWindow inAServer() throws InterruptedException {
        PersonWindow pw = open(new MockChatService());
        pw.person.press(ChatsPress.row(pw, ".chat-list", ChatColumnPressUiTest.SERVER));
        FxWait.until("its channels show", () -> ChatColumnPressUiTest.SERVER.equals(ChatsPress.place(pw).spaceId()));
        return pw;
    }

    /** A chat other than the open one, pressed with the pointer in {@code list}: it opens and its box has the keyboard. */
    private static void aPressOpensItIntoTheBox(PersonWindow pw, String list) throws InterruptedException {
        String open = pw.view.currentChatId();
        Node row = pw.find(list + " row", n -> n instanceof javafx.scene.control.ListCell<?> c && c.getItem() instanceof ChatList.Row r
                && r.kind() == ChatList.Kind.CHAT && !r.id().equals(open) && ChatsPress.inside(n, list.substring(1)) && PersonWindow.shown(n));
        String id = FxWait.fx(() -> ((ChatList.Row) Present.of(((javafx.scene.control.ListCell<?>) row).getItem())).id());
        pw.person.press(row);
        FxWait.until("the chat pressed opens: " + id, () -> id.equals(pw.view.currentChatId()));
        FxWait.settled();
        assertTrue(FxWait.fx(() -> pw.view.lookup(".composer-input").isFocused()),
                "pressed with the pointer, the keyboard in its message box, not " + FxWait.fx(() -> pw.stage.getScene().getFocusOwner()));
    }

    @Test
    void aFoldersChatPressedOpensWithTheKeyboardInItsBox() throws Exception {
        aPressOpensItIntoTheBox(inAFolder(), ".folder-chats");
    }

    @Test
    void aServersChannelPressedOpensWithTheKeyboardInItsBox() throws Exception {
        aPressOpensItIntoTheBox(inAServer(), ".space-list");
    }

    /** F6 into the inbox with no row chosen (no chat open): the keyboard is on the list, a first row chosen that redraws keep, and nothing opens by itself. */
    @Test
    void f6IntoAListWithNothingChosenLeavesTheKeyboardThere() throws Exception {
        PersonWindow pw = PersonWindow.open(new MockChatService(), "");
        w = pw;
        @SuppressWarnings("unchecked") // the inbox's items are the core's rows
        ListView<ChatList.Row> list = (ListView<ChatList.Row>) pw.find("the inbox", n -> n instanceof ListView<?> && inbox(n));
        assertTrue(FxWait.fx(() -> list.getSelectionModel().isEmpty()), "nothing chosen at first");
        for (int zone = 0; zone < 5 && !FxWait.fx(list::isFocused); zone++) pw.person.keys(KeyCode.F6);
        FxWait.settled();
        assertTrue(FxWait.fx(list::isFocused), "F6 leaves the keyboard on the list, not " + FxWait.fx(() -> pw.stage.getScene().getFocusOwner()));
        assertNull(pw.view.currentChatId(), "reaching the list opens nothing");
        assertFalse(FxWait.fx(() -> list.getSelectionModel().isEmpty()), "a first row chosen to start from");
        FxWait.onFx(() -> pw.view.list().refresh()); // the core changed meanwhile, as it does at any time
        FxWait.settled();
        assertFalse(FxWait.fx(() -> list.getSelectionModel().isEmpty()), "a redraw keeps the row the keyboard is on");
        assertNull(pw.view.currentChatId(), "and opens nothing");
    }

    /** F6 (up to a round of zones) until {@code list} has the keyboard. */
    private static void f6To(PersonWindow pw, ListView<?> list) throws InterruptedException {
        for (int zone = 0; zone < 5 && !FxWait.fx(list::isFocused); zone++) pw.person.keys(KeyCode.F6);
        FxWait.until("the list has the keyboard", list::isFocused);
    }

    /**
     * Arrowed through the inbox, then the chat open left the list (another network's chats shown, its row gone, nothing
     * chosen): F6 back into the list chooses a first row to start from, and opens nothing.
     */
    @Test
    void f6BackIntoTheInboxAfterItsChosenRowWentOpensNothing() throws Exception {
        PersonWindow pw = open(new MockChatService());
        downOpensTheNext(pw, "the inbox", ListArrowsPressUiTest::inbox);
        String arrowed = Present.of(pw.view.currentChatId());
        app.unichat.model.Network other = Present.of(pw.svc.chat(arrowed)).network() == app.unichat.model.Network.TELEGRAM
                ? app.unichat.model.Network.WHATSAPP : app.unichat.model.Network.TELEGRAM;
        pw.person.press(ChatsPress.rail(pw, other.displayName()));
        FxWait.until(other + "'s chats show", () -> ChatsPress.place(pw).network() == other);
        @SuppressWarnings("unchecked") // the inbox's items are the core's rows
        ListView<ChatList.Row> list = (ListView<ChatList.Row>) pw.find("the inbox", n -> n instanceof ListView<?> && inbox(n));
        FxWait.until("nothing chosen in it", () -> list.getSelectionModel().isEmpty());
        f6To(pw, list);
        FxWait.settled();
        assertEquals(arrowed, pw.view.currentChatId(), "F6 into the list opens nothing");
    }

    /**
     * Arrowed through a server's channels, then a chat outside the server opened from outside (a notification): F6 back
     * into the channels chooses a first one to start from, and opens nothing.
     */
    @Test
    void f6BackIntoAServersChannelsAfterTheOpenChatLeftThemOpensNothing() throws Exception {
        PersonWindow pw = inAServer();
        downOpensTheNext(pw, "the channels", n -> n.getStyleClass().contains("space-list"));
        FxWait.onFx(() -> pw.view.openChatId(PersonWindow.FAMILY));
        FxWait.until("the family's chat opens from outside", () -> PersonWindow.FAMILY.equals(pw.view.currentChatId()));
        FxWait.until("still in the server", () -> ChatColumnPressUiTest.SERVER.equals(ChatsPress.place(pw).spaceId()));
        @SuppressWarnings("unchecked") // the channels are the core's rows
        ListView<ChatList.Row> channels = (ListView<ChatList.Row>) pw.find("the channels",
                n -> n instanceof ListView<?> && n.getStyleClass().contains("space-list"));
        FxWait.until("no channel chosen", () -> channels.getSelectionModel().isEmpty());
        f6To(pw, channels);
        FxWait.settled();
        assertEquals(PersonWindow.FAMILY, pw.view.currentChatId(), "F6 into the channels opens nothing");
    }

    @Test
    @Covers("chats/FolderView.java:configureChats.chatList.getSelectionModel")
    void downInAFolderOpensTheChatBelow() throws Exception {
        downOpensTheNext(inAFolder(), "the folder's chats", n -> n.getStyleClass().contains("folder-chats"));
    }

    /**
     * The window's list role with the list drawn again once before the core hears a server opened (a change of the core,
     * or the window's own redraw, queued ahead of it), the rest passed on as they are; {@code changed} keeps what hears
     * the core's changes, for the test to have it draw again.
     */
    private static ChatList drawnFirst(ChatList real, String server, java.util.concurrent.atomic.AtomicReference<Runnable> changed) {
        return (ChatList) java.lang.reflect.Proxy.newProxyInstance(ChatList.class.getClassLoader(),
                new Class<?>[] {ChatList.class}, (proxy, m, args) -> {
                    if (m.getName().equals("onChanged")) changed.set((Runnable) args[0]);
                    if (m.getName().equals("open") && server.equals(args[0]) && changed.get() != null) {
                        changed.get().run();
                        java.util.concurrent.CompletableFuture<Void> drawn = new java.util.concurrent.CompletableFuture<>();
                        Platform.runLater(() -> drawn.complete(null)); // after the redraw just asked
                        drawn.get();
                    }
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        Throwable cause = e.getCause();
                        throw cause == null ? e : cause;
                    }
                });
    }

    /**
     * A server pressed while the list draws again before the core moves, and again once it's shown (the core changing as
     * it does at any time): its channels take the keyboard, a first channel chosen to arrow on from, and keep both.
     */
    @Test
    void aServerPressedTakesTheKeyboardToItsChannelsThoughOtherDrawsComeBeforeAndAfter() throws Exception {
        java.util.concurrent.atomic.AtomicReference<Runnable> changed = new java.util.concurrent.atomic.AtomicReference<>();
        PersonWindow pw = PersonWindow.open(new MockChatService(), PersonWindow.FAMILY,
                r -> new app.unichat.api.WindowRoles(r.place(), r.bars(), drawnFirst(r.list(), ChatColumnPressUiTest.SERVER, changed), r.settings(),
                        r.look(), r.signIns(), r.newChat(), r.older(), r.commands(), r.timeline(), r.messageBox(), r.writing(), r.forwards(),
                        r.picks()));
        w = pw;
        pw.person.press(ChatsPress.row(pw, ".chat-list", ChatColumnPressUiTest.SERVER));
        FxWait.until("its channels show", () -> ChatColumnPressUiTest.SERVER.equals(ChatsPress.place(pw).spaceId()));
        FxWait.settled();
        @SuppressWarnings("unchecked") // the channels are the core's rows
        ListView<ChatList.Row> channels = (ListView<ChatList.Row>) pw.find("the channels",
                n -> n instanceof ListView<?> && n.getStyleClass().contains("space-list"));
        int draws = pw.view.list().draws();
        Present.of(changed.get()).run(); // the core changed once more, the channels on show
        FxWait.until("the list drawn again", () -> pw.view.list().draws() > draws);
        FxWait.settled();
        assertTrue(FxWait.fx(channels::isFocused), "the channels have the keyboard, not " + FxWait.fx(() -> pw.stage.getScene().getFocusOwner()));
        assertFalse(FxWait.fx(() -> channels.getSelectionModel().isEmpty()), "a channel chosen to arrow on from");
    }

    @Test
    @Covers("chats/SpaceChannelsView.java:configureList.list.getSelectionModel")
    void downInAServersChannelsOpensTheChannelBelow() throws Exception {
        downOpensTheNext(inAServer(), "the channels", n -> n.getStyleClass().contains("space-list"));
    }
}

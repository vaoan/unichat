package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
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
        FxWait.until(what + " has the keyboard", list::isFocused);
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
        FxWait.until("the chat below opens: " + expected, () -> expected.equals(pw.view.currentChatId()));
        FxWait.settled(); // the chat drawn, and whatever it does with the keyboard done
        assertTrue(FxWait.fx(list::isFocused), "the keyboard stays in the list, to arrow on: it went to "
                + FxWait.fx(() -> list.getScene().getFocusOwner()));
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

    @Test
    @Covers("chats/FolderView.java:configureChats.chatList.getSelectionModel")
    void downInAFolderOpensTheChatBelow() throws Exception {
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
        downOpensTheNext(pw, "the folder's chats", n -> n.getStyleClass().contains("folder-chats"));
    }

    @Test
    @Covers("chats/SpaceChannelsView.java:configureList.list.getSelectionModel")
    void downInAServersChannelsOpensTheChannelBelow() throws Exception {
        PersonWindow pw = open(new MockChatService());
        pw.person.press(ChatsPress.row(pw, ".chat-list", ChatColumnPressUiTest.SERVER));
        FxWait.until("its channels show", () -> ChatColumnPressUiTest.SERVER.equals(ChatsPress.place(pw).spaceId()));
        downOpensTheNext(pw, "the channels", n -> n.getStyleClass().contains("space-list"));
    }
}

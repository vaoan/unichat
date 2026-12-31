package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A row of the chat list, pressed as a person does: it opens its chat; the other button, or the menu key, its menu. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ChatRowPressUiTest {
    static final String ANDRES = "!andres:demo";

    private @Nullable PersonWindow w;

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow open(MockChatService svc, String chat) throws InterruptedException {
        w = PersonWindow.open(svc, chat);
        return w;
    }

    @Test
    @Covers({"chats/ChatRowCell.java:ChatRowCell.setOnMouseClicked", "chats/KeyedSelection.java:of.list.addEventFilter"})
    void aRowPressedOpensItsChat() throws Exception {
        PersonWindow pw = open(new MockChatService(), PersonWindow.FAMILY);
        Node andres = ChatsPress.row(pw, ".chat-list", ANDRES);
        Person.accessible(andres);
        pw.person.press(andres);
        FxWait.until("Andrés's chat opens", () -> ANDRES.equals(pw.view.currentChatId()));
        assertTrue(FxWait.fx(() -> andres.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("current"))),
                "its row is the current one");
        FxWait.settled();
        assertTrue(FxWait.fx(() -> pw.view.lookup(".composer-input").isFocused()),
                "a row pressed with the pointer puts the keyboard in the message box, not " + FxWait.fx(() -> pw.stage.getScene().getFocusOwner()));
    }

    /** The demo, counting each time the core opens row {@code id} as a row (its open from the list asks for the chat once). */
    private static final class CountingOpens extends MockChatService {
        private final String id;
        final java.util.concurrent.atomic.AtomicInteger opens = new java.util.concurrent.atomic.AtomicInteger();

        CountingOpens(String id) { this.id = id; }

        @Override public app.unichat.model.@org.jspecify.annotations.Nullable Chat chat(String chatId) {
            // Asked by ChatOpening.open itself (once per open of a row), not by what the open sets off while it runs.
            if (chatId.equals(id) && StackWalker.getInstance().walk(f -> f.skip(1).findFirst()
                    .filter(x -> x.getClassName().endsWith(".ChatOpening") && "open".equals(x.getMethodName())).isPresent())) {
                opens.incrementAndGet();
            }
            return super.chat(chatId);
        }
    }

    @Test
    void oneRowPressedAsksTheCoreToOpenItOnce() throws Exception {
        CountingOpens svc = new CountingOpens(ANDRES);
        PersonWindow pw = open(svc, PersonWindow.FAMILY);
        pw.person.press(ChatsPress.row(pw, ".chat-list", ANDRES));
        FxWait.until("Andrés's chat opens", () -> ANDRES.equals(pw.view.currentChatId()));
        FxWait.settled();
        assertEquals(1, svc.opens.get(), "one press, one open asked of the core");
    }

    @Test
    @Covers({"chats/ChatRowCell.java:ChatRowCell.setOnContextMenuRequested", "chats/ChatMenus.java:drawn.m"})
    void aRowsMenuStaysWhileThePointerGoesToItAndItsItemDoesWhatItSays() throws Exception {
        MockChatService svc = new MockChatService();
        PersonWindow pw = open(svc, PersonWindow.FAMILY);
        Node andres = ChatsPress.row(pw, ".chat-list", ANDRES);
        pw.person.opensByRightPress(andres).staysWhilePointerLeaves().dismiss();
        boolean was = Present.of(svc.chat(ANDRES)).pinned();
        Person.Opened menu = pw.person.opensByRightPress(ChatsPress.row(pw, ".chat-list", ANDRES));
        menu.staysWhilePointerLeaves();
        menu.choose(I18n.t(was ? "chatMenu.unpin" : "chatMenu.pin"));
        menu.closed();
        FxWait.until("the core pinned it", () -> Present.of(svc.chat(ANDRES)).pinned() != was);
    }

    @Test
    @Covers({"chats/ChatMenus.java:drawn.tick", "chats/ChatMenus.java:drawn.sub"})
    void aFoldersTickInARowsMenuPutsTheChatInIt() throws Exception {
        MockChatService svc = new MockChatService();
        String work = svc.createFolder("Trabajo");
        PersonWindow pw = open(svc, PersonWindow.FAMILY);
        Person.Opened menu = pw.person.opensByRightPress(ChatsPress.row(pw, ".chat-list", ANDRES));
        Person.Opened folders = menu.submenu(I18n.t("chatMenu.folders"));
        folders.choose("Trabajo");
        menu.closed();
        FxWait.until("the chat is in the folder", () -> svc.folders().stream().filter(f -> f.id().equals(work)).findFirst().orElseThrow()
                .chatKeys().contains(Present.of(svc.chat(ANDRES)).prefKey()));
    }

    @Test
    @Covers("chats/ChatMenus.java:onMenuKey.list.setOnContextMenuRequested")
    void theMenuKeyOnTheListOpensTheSelectedRowsMenu() throws Exception {
        PersonWindow pw = open(new MockChatService(), PersonWindow.FAMILY);
        Node list = pw.find(".chat-list");
        FxWait.settled(); // the chat the window opens with may take the keyboard as it's drawn: reached after that, as a person does
        for (int zone = 0; zone < 5 && !FxWait.fx(list::isFocused); zone++) {
            pw.person.keys(javafx.scene.input.KeyCode.F6); // F6 goes zone by zone (rail, list, chat, box, panel), as a person reaches the list
        }
        FxWait.until("the list has the keyboard", list::isFocused); // focusWithin stayed true with the box focused (a stale count)
        Person.Opened menu = pw.person.opensByMenuKey(list);
        assertTrue(FxWait.fx(menu::texts).contains(I18n.t("chatMenu.archive")) || FxWait.fx(menu::texts).contains(I18n.t("chatMenu.unarchive")),
                "the row's own menu: " + FxWait.fx(menu::texts));
        menu.staysWhilePointerLeaves().dismiss();
    }
}

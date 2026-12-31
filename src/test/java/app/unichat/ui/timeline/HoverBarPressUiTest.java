package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.ScriptedChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.stage.Popup;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message's hover bar as a person uses it: the pointer onto the row shows it, each button pressed with the pointer, and
 * what one opens (the menu, the quick reactions, the picker) stays while the pointer goes from the row to it. The bar is
 * out of the Tab order on purpose; the keyboard has the same through the message's keys (Enter, R).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class HoverBarPressUiTest {
    private static final String CHAT = PersonWindow.FAMILY;
    /** Every reaction the window asked the core for: chat, message, emoji. */
    private final List<List<String>> reacted = new CopyOnWriteArrayList<>();
    private @Nullable PersonWindow w;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach makes it
    private ScriptedChatService svc;

    @BeforeEach
    void open() throws Exception {
        svc = new ScriptedChatService() {
            @Override public java.util.concurrent.CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
                reacted.add(List.of(chatId, messageId, emoji));
                return super.toggleReaction(chatId, messageId, emoji);
            }
        };
        w = PersonWindow.open(svc, CHAT);
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (w != null) w.close();
        } finally {
            // The reactions a test puts on count towards the quick ones: none left for the next test.
            java.nio.file.Files.deleteIfExists(app.unichat.settings.Settings.dataDir().resolve("media-library.json"));
            app.unichat.service.picks.Libraries.forget();
        }
    }

    private PersonWindow w() {
        return Present.of(w);
    }

    private Message text() {
        List<Message> texts = Rows.messages(w(), CHAT).stream().filter(m -> m.type() == MessageType.TEXT && !m.deleted()).toList();
        return texts.get(texts.size() - 2);
    }

    @Test
    @Covers({"timeline/MessageActionsUi.java:hoverActions.more", "timeline/MessageActionsUi.java:messageMenu.item"})
    void theMoreButtonsMenuStaysWhileThePointerGoesToItAndItsItemDoesItsThing() throws Exception {
        Message m = text();
        Node more = Rows.barButton(w(), m, "message.more");
        Person.accessible(more);
        Person.Opened menu = w().person.opens(more).staysWhilePointerLeaves();
        assertTrue(FxWait.fx(() -> more.getParent().isVisible()), "the bar stays with its menu open");
        menu.dismiss();
        FxWait.until("the pointer gone and the menu closed, the bar goes", () -> !more.getParent().isVisible());

        menu = w().person.opens(Rows.barButton(w(), m, "message.more"));
        menu.choose(I18n.t("message.reply"));
        menu.closed();
        assertEquals(Rows.replying(m), ComposerHands.banner(w()), "the menu's Reply answers it");
    }

    @Test
    @Covers("timeline/MessageActionsUi.java:hoverActions.message.reply")
    void theReplyButtonAnswersTheMessageFromTheBox() throws Exception {
        Message m = text();
        Node reply = Rows.barButton(w(), m, "message.reply");
        Person.accessible(reply);
        w().person.press(reply);
        assertEquals(Rows.replying(m), ComposerHands.banner(w()));
        assertTrue(FxWait.fx(ComposerHands.box(w())::isFocused), "the box has the keyboard to write the answer");
    }

    @Test
    @Covers({"timeline/MessageActionsUi.java:hoverActions.message.react", "timeline/MessageActionsUi.java:reactionPopup.b"})
    void theQuickReactionsStayWhileThePointerGoesToThemAndOneReacts() throws Exception {
        Message m = text();
        Node react = Rows.barButton(w(), m, "message.react");
        Person.accessible(react);
        Person.Opened quick = w().person.opens(react).staysWhilePointerLeaves();
        quick.dismiss();

        Person.Opened again = w().person.opens(Rows.barButton(w(), m, "message.react"));
        Button first = FxWait.fx(() -> (Button) ((javafx.scene.Parent) ((Popup) again.popup).getContent().getFirst()).getChildrenUnmodifiable().getFirst());
        Person.accessible(first);
        String emoji = FxWait.fx(first::getText);
        w().person.press(first);
        again.closed();
        FxWait.until("the core is asked to react", () -> !reacted.isEmpty());
        assertEquals(List.of(List.of(CHAT, m.id(), emoji)), reacted);
    }

    @Test
    @Covers("timeline/MessageActionsUi.java:reactionPopup.message.moreEmojis")
    void thePlusOpensThePickerWhichStaysWhileThePointerGoesToIt() throws Exception {
        Message m = text();
        Person.Opened quick = w().person.opens(Rows.barButton(w(), m, "message.react"));
        Node plus = FxWait.fx(() -> ((javafx.scene.Parent) ((Popup) quick.popup).getContent().getFirst()).getChildrenUnmodifiable().getLast());
        Person.accessible(plus);
        assertEquals(I18n.t("message.moreEmojis"), FxWait.fx(plus::getAccessibleText));
        w().person.press(plus);
        FxWait.until("the quick ones make way", () -> !quick.popup.isShowing());
        Node anchor = Rows.barButton(w(), m, "message.react");
        Person.Opened picker = w().person.openFrom(anchor);
        picker.staysWhilePointerLeaves();
        picker.dismiss();
        assertTrue(reacted.isEmpty(), "dismissed: nothing reacted");
    }

    @Test
    @Covers("timeline/MessageActionsUi.java:reactions.b")
    void aReactionsPillTakesMineAwayOrPutsItOn() throws Exception {
        Message photo = Rows.newest(w(), CHAT, x -> !x.reactions().isEmpty());
        Node pill = Rows.in(w(), photo, ".reaction-pill");
        Person.accessible(pill);
        String emoji = photo.reactions().keySet().iterator().next();
        w().person.press(pill);
        FxWait.until("the core is asked", () -> !reacted.isEmpty());
        assertEquals(List.of(List.of(CHAT, photo.id(), emoji)), reacted);
    }

    @Test
    @Covers("key:MESSAGE_MENU")
    void theKeysMenuStaysWhenTheListDrawsItsRowsAgain() throws Exception {
        w().person.press(Rows.bubble(w(), text())); // picked, the list has the keyboard
        Node list = w().find(".timeline");
        Person.Opened menu = w().person.opensByKeysOnItsWindow(list, KeyCode.ENTER);
        FxWait.onFx(() -> ((javafx.scene.control.ListView<?>) list).refresh()); // every cell made anew
        FxWait.settled();
        assertTrue(FxWait.fx(() -> menu.popup.isShowing()), "the menu isn't the row's: it stays");
        menu.dismiss();
    }

    @Test
    @Covers("timeline/MessageActionsUi.java:hoverActions.more")
    void theMoreButtonsMenuStaysWhenItsRowChanges() throws Exception {
        Message m = text();
        Node more = Rows.barButton(w(), m, "message.more");
        Person.Opened menu = w().person.opens(more);
        svc.rewrite(CHAT, m.id(), x -> x.addReaction("👍", "@bea")); // a reaction arriving draws its row again
        FxWait.until("the row drawn again: the ⋯ pressed has left the scene", () -> more.getScene() == null);
        assertTrue(FxWait.fx(() -> menu.popup.isShowing()), "the menu isn't the button's: it stays");
        menu.choose(I18n.t("message.reply"));
        menu.closed();
        assertEquals(Rows.replying(m), ComposerHands.banner(w()), "and it's still that message's");
    }

    /** Without the pointer: the message picked with the arrows, Enter opens its menu and R answers it. */
    @Test
    @Covers({"key:MESSAGE_MENU", "key:REPLY"})
    void theKeyboardOpensAMessagesMenuAndAnswersIt() throws Exception {
        Message m = text();
        Node bubble = Rows.bubble(w(), m);
        w().person.press(bubble); // the row is picked and the list has the keyboard
        Node list = w().find(".timeline");
        assertTrue(FxWait.fx(list::isFocused), "the messages have the keyboard");
        Person.Opened menu = w().person.opensByKeys(list, KeyCode.ENTER);
        assertTrue(FxWait.fx(menu::texts).contains(I18n.t("message.reply")), "its menu: " + FxWait.fx(menu::texts));
        menu.dismiss();
        w().person.keys(KeyCode.R);
        assertEquals(Rows.replying(m), ComposerHands.banner(w()));
        assertFalse(ComposerHands.banner(w()).isEmpty());
    }
}

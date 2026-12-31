package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.PinnedMessages;
import app.unichat.service.ScriptedChatService;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.media.SaveAsChoice;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message's menu as a person uses it: a right-click on its bubble opens it, it stays while the pointer goes onto it, and
 * each item pressed with the pointer does what it says. And the same through the message's keys.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MessageMenuPressUiTest {
    private static final String ANDRES = "!andres:demo";
    private final List<List<String>> reacted = new CopyOnWriteArrayList<>();
    private final ScriptedChatService svc = new ScriptedChatService() {
        @Override public java.util.concurrent.CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
            reacted.add(List.of(chatId, messageId, emoji));
            return super.toggleReaction(chatId, messageId, emoji);
        }
    };
    private final WindowSlot window = new WindowSlot();
    private final Opening.Opener opener = Opening.opener();

    @AfterEach
    void close() throws Exception {
        try {
            window.close();
        } finally {
            Opening.openWith(opener);
            SaveAsChoice.dialog();
            for (String chat : List.of(ANDRES, PersonWindow.FAMILY)) {
                for (var p : PinnedMessages.get().of(chat)) PinnedMessages.get().unpin(chat, p.messageId());
            }
            Files.deleteIfExists(app.unichat.settings.Settings.dataDir().resolve("media-library.json"));
            app.unichat.service.picks.Libraries.forget();
        }
    }

    /** Andrés' chat: mine, the one before his answer to it. */
    private Message mine(PersonWindow w) {
        return Rows.newest(w, ANDRES, m -> m.outgoing() && m.type() == MessageType.TEXT);
    }

    /** The label of {@code m}'s menu item that starts as {@code key}'s text does before its value. */
    private static String itemStarting(Person.Opened menu, String key) throws InterruptedException {
        String start = I18n.t(key, "\u0000").split("\u0000")[0];
        return FxWait.fx(menu::texts).stream().filter(t -> t.startsWith(start)).findFirst()
                .orElseThrow(() -> new AssertionError("no \"" + start + "…\" in " + menu.texts()));
    }

    @Test
    @Covers({"timeline/MessageRowView.java:bubble.bubble.setOnContextMenuRequested", "act:REPLY"})
    void aRightClickOpensTheMenuWhichStaysWhileThePointerGoesToItAndReplies() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message m = mine(w);
        Person.Opened menu = Rows.menu(w, m).staysWhilePointerLeaves();
        menu.dismiss();
        Rows.choose(w, m, I18n.t("message.reply"));
        assertEquals(Rows.replying(m), ComposerHands.banner(w));
    }

    /** Right-clicked just after its chat opened, the newest row was drawn again and its menu closed with the old bubble. */
    @Test
    void theNewestMessagesMenuStaysWhenItsRowIsDrawnAgainJustAfterTheChatOpens() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message newest = Rows.newest(w, ANDRES, x -> x.type() == MessageType.TEXT && !x.deleted());
        Node bubble = Rows.bubble(w, newest);
        Person.Opened menu = w.person.opensByRightPressOnItsWindow(bubble);
        // Its row drawn again for sure (it may be by itself, the press picking it): a reaction arriving.
        svc.rewrite(ANDRES, newest.id(), x -> x.addReaction("👍", "@bea"));
        FxWait.until("the row drawn again: the bubble pressed has left the scene", () -> bubble.getScene() == null);
        menu.staysWhilePointerLeaves();
        assertTrue(FxWait.fx(menu::texts).contains(I18n.t("message.reply")), "and it's the message's menu");
        menu.dismiss();
    }

    @Test
    @Covers({"act:COPY", "key:COPY"})
    void copyFromTheMenuAndWithTheShortcutPutsItsTextOnTheClipboard() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message m = mine(w);
        Rows.choose(w, m, I18n.t("message.copyText"));
        assertEquals(m.body(), Rows.clipboard());
        FxWait.onFx(() -> Clipboard.getSystemClipboard().clear());
        w.person.press(Rows.bubble(w, m)); // picked, the list has the keyboard
        w.person.shortcut(KeyCode.C);
        assertEquals(m.body(), Rows.clipboard());
    }

    @Test
    @Covers({"act:EDIT", "key:EDIT", "key:TO_COMPOSER"})
    void editFromTheMenuAndWithItsKeyPutsTheTextInTheBoxToChange() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message m = mine(w);
        Rows.choose(w, m, I18n.t("message.edit"));
        assertTrue(FxWait.fx(() -> w.view.thread().composer().isEditing()), "the box edits it");
        assertEquals(m.body(), FxWait.fx(ComposerHands.box(w)::getText));
        w.person.keys(KeyCode.ESCAPE); // the box's Esc ends the edit
        FxWait.until("no longer editing", () -> !w.view.thread().composer().isEditing());

        w.person.press(Rows.bubble(w, m));
        w.person.keys(KeyCode.E);
        assertTrue(FxWait.fx(() -> w.view.thread().composer().isEditing()), "E edits the picked one");
        w.person.keys(KeyCode.ESCAPE);
        FxWait.until("no longer editing", () -> !w.view.thread().composer().isEditing());

        w.person.press(Rows.bubble(w, m));
        Node list = w.find(".timeline");
        assertTrue(FxWait.fx(list::isFocused));
        w.person.keys(KeyCode.ESCAPE); // Esc on the messages: to the box
        assertTrue(FxWait.fx(ComposerHands.box(w)::isFocused), "Esc takes the keyboard to the box");
    }

    @Test
    @Covers({"act:PIN", "act:UNPIN", "timeline/PinnedBar.java:PinnedBar.go", "timeline/PinnedBar.java:PinnedBar.pinned.unpin"})
    void pinningShowsTheBarWhichGoesToItAndUnpins() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message first = Rows.messages(w, ANDRES).getFirst();
        Rows.choose(w, first, I18n.t("message.pin"));
        Node bar = w.find(".pinned-bar");
        FxWait.until("the pinned bar shows", bar::isVisible);
        Node go = w.find(".pinned-go");
        Person.reachable(go);
        w.person.press(go);
        FxWait.until("it went to the pinned one", () -> first.equals(w.view.thread().selectedMessage()));
        Node unpin = w.find(".pinned-unpin");
        Person.reachable(unpin);
        w.person.press(unpin);
        FxWait.until("unpinned, the bar goes", () -> !bar.isVisible());
        assertTrue(PinnedMessages.get().of(ANDRES).isEmpty());

        Rows.choose(w, first, I18n.t("message.pin"));
        FxWait.until("pinned again", bar::isVisible);
        Rows.choose(w, first, I18n.t("message.unpin"));
        FxWait.until("unpinned from its menu", () -> !bar.isVisible());
    }

    @Test
    @Covers("act:REACT")
    void aReactionInTheMenuReactsWithIt() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message m = mine(w);
        Person.Opened menu = Rows.menu(w, m);
        String item = itemStarting(menu, "message.reactWith");
        menu.choose(item);
        menu.closed();
        FxWait.until("the core is asked", () -> !reacted.isEmpty());
        assertEquals(ANDRES, reacted.getFirst().get(0));
        assertEquals(m.id(), reacted.getFirst().get(1));
        assertEquals(I18n.t("message.reactWith", reacted.getFirst().get(2)), item);
    }

    /** The id of the message the list has selected, "" for none: the row's message is the core's, not the one the test holds. */
    private static String selected(PersonWindow w) {
        Message m = w.view.thread().selectedMessage();
        return m == null ? "" : m.id();
    }

    @Test
    @Covers({"act:GO_TO_REPLIED", "timeline/MessageRowView.java:replyQuote.quote.setOnMouseClicked"})
    void anAnswerGoesToWhatItAnswersFromItsMenuAndItsQuote() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message answer = Rows.newest(w, ANDRES, m -> m.replyToId() != null);
        Message answered = Rows.messages(w, ANDRES).stream().filter(m -> m.id().equals(answer.replyToId())).findFirst().orElseThrow();
        Rows.choose(w, answer, I18n.t("message.goToReplied"));
        FxWait.until("gone to the original", () -> selected(w).equals(answered.id()));

        FxWait.onFx(() -> w.view.thread().jumpToMessage(Rows.messages(w, ANDRES).getFirst())); // somewhere else
        Node quote = Rows.in(w, answer, ".reply-quote");
        w.person.press(quote);
        FxWait.until("the quote went to the original", () -> selected(w).equals(answered.id()));
    }

    @Test
    @Covers({"act:OPEN_LINK", "timeline/HtmlView.java:line.link"})
    void aLinkOpensFromItsMenuAndFromItsText() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message link = Rows.newest(w, ANDRES, m -> m.body().startsWith("https://"));
        Person.Opened menu = Rows.menu(w, link);
        menu.choose(itemStarting(menu, "message.openLink"));
        menu.closed();
        FxWait.until("the browser is asked", () -> !w.links.isEmpty());
        assertEquals(List.of(link.body()), w.links);

        javafx.scene.control.ListCell<?> row = Rows.show(w, link);
        Node text = FxWait.fx(() -> Present.of(row.lookupAll(".hyperlink").stream()
                .filter(n -> n instanceof javafx.scene.control.Hyperlink h && link.body().contains(h.getText().replace("…", ""))).findFirst().orElse(null)));
        Person.reachable(text);
        w.person.press(text);
        FxWait.until("the text's link opens it too", () -> w.links.size() == 2);
        assertEquals(link.body(), w.links.get(1));
    }

    @Test
    @Covers({"act:VIEW", "act:OPEN_FILE", "act:SAVE_AS"})
    void aPhotoIsViewedOpenedAndSavedFromItsMenu() throws Exception {
        List<Path> handedOver = new CopyOnWriteArrayList<>();
        Opening.openWith(handedOver::add);
        Path target = app.unichat.TestTemp.folder().resolve("guardada-" + System.nanoTime() + ".png");
        SaveAsChoice.answer(target.toFile());
        PersonWindow w = window.open(svc, PersonWindow.FAMILY);
        Message photo = Rows.newest(w, PersonWindow.FAMILY, m -> m.type() == MessageType.IMAGE);

        Person.Opened menu = Rows.menu(w, photo);
        menu.choose(I18n.t("message.view"));
        FxWait.until("its viewer opens", () -> viewer(w) != null);
        FxWait.onFx(() -> Present.of(viewer(w)).close());
        menu.closed(); // the viewer closed, the window is as it was

        Rows.choose(w, photo, I18n.t("message.openFile"));
        FxWait.until("the system's app is asked", () -> !handedOver.isEmpty());
        assertTrue(Files.exists(handedOver.getFirst()), "its downloaded file");

        Rows.choose(w, photo, I18n.t("message.saveAs"));
        FxWait.until("said saved", () -> Rows.toastNow(w).equals(I18n.t("saver.saved", String.valueOf(target.getFileName()))));
        assertTrue(Files.size(target) > 0, "saved where the person chose");
    }

    /** A window other than the main one, showing: the photo's viewer. */
    private static @Nullable Stage viewer(PersonWindow w) {
        for (Window x : Window.getWindows()) if (x instanceof Stage s && s != w.stage && s.isShowing()) return s;
        return null;
    }
}

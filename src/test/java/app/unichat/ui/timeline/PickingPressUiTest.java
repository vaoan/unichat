package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.Forwards;
import app.unichat.api.GifConversion;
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
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Picking messages as a person does: started from a message's menu, more picked with the pointer or the keys, the bar's
 * buttons pressed, and the sheets that follow (forwarding, deleting) answered with the pointer.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PickingPressUiTest {
    private static final String ANDRES = "!andres:demo";
    private static final String TO = PersonWindow.FAMILY;
    /** While set, a forward waits for the test to let it go. */
    private volatile @Nullable CompletableFuture<Void> held;
    /** Whether the last forward went with its GIFs as GIFs. */
    private volatile boolean asGifs;
    private final ScriptedChatService svc = new ScriptedChatService() {
        @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
            asGifs = gifs;
            CompletableFuture<Void> h = held;
            return h == null ? super.forward(chatId, message, gifs) : h.thenCompose(x -> super.forward(chatId, message, gifs));
        }
    };
    private @Nullable PersonWindow opened;

    @AfterEach
    void close() throws Exception {
        CompletableFuture<Void> h = held;
        if (h != null) h.complete(null);
        if (opened != null) opened.close();
        Core.use(GifConversion.NONE);
    }

    private PersonWindow open() throws InterruptedException {
        opened = PersonWindow.open(svc, ANDRES);
        return Present.of(opened);
    }

    private static List<Message> texts(PersonWindow w) {
        return Rows.messages(w, ANDRES).stream().filter(m -> m.type() == MessageType.TEXT && !m.deleted()).toList();
    }

    private static String count(PersonWindow w) throws InterruptedException {
        return FxWait.fx(() -> w.view.lookup(".selection-count") instanceof Label l && l.isVisible() ? l.getText() : "");
    }

    /** The picking bar's last button: forward, delete or capture what's picked. */
    private static Node go(PersonWindow w) throws InterruptedException {
        Node bar = w.find(".selection-bar");
        return FxWait.fx(() -> ((javafx.scene.Parent) bar).getChildrenUnmodifiable().getLast());
    }

    @Test
    @Covers({"act:FORWARD", "timeline/MessageSelection.java:send", "timeline/ForwardSheet.java:open.go", "timeline/ForwardSheet.java:Saying.b",
            "timeline/ChatChooser.java:ChatCell.setOnMouseClicked", "timeline/ChatChooser.java:sync.check", "timeline/ForwardBar.java:ForwardBar.forwardBar.close"})
    void forwardingPicksWithThePointerAndTheSheetSendsWhereChosen() throws Exception {
        PersonWindow w = open();
        List<Message> texts = texts(w);
        Message first = texts.get(texts.size() - 2);
        Message last = texts.getLast();
        Rows.choose(w, first, I18n.t("message.forward"));
        String one = count(w);
        assertFalse(one.isEmpty(), "picking started with it");
        w.person.press(Rows.bubble(w, last));
        FxWait.until("a press picks another", () -> !count(w).equals(one));

        Node send = go(w);
        Person.reachable(send);
        w.person.press(send);
        Node sheet = w.find(".forward-sheet");
        Node goButton = FxWait.fx(() -> Present.of(sheet.lookup(".primary-button")));
        assertTrue(FxWait.fx(goButton::isDisabled), "nowhere chosen yet");
        ListCell<?> family = (ListCell<?>) w.find("the family's row", n -> n instanceof ListCell<?> c
                && c.getItem() instanceof Forwards.Target t && t.chatId().equals(TO));
        w.person.press(family); // its middle: the chat's name, not its tick
        FxWait.until("a press on the row chooses it", () -> !goButton.isDisabled());
        CheckBox check = (CheckBox) FxWait.fx(() -> Present.of(family.lookup(".check-box")));
        w.person.press(check);
        FxWait.until("its tick takes it away", () -> goButton.isDisabled() && !check.isSelected());
        w.person.press(check);
        FxWait.until("and puts it back", () -> !goButton.isDisabled() && check.isSelected());

        CheckBox says = (CheckBox) FxWait.fx(() -> sheet.lookupAll(".check-box").stream()
                .filter(n -> n instanceof CheckBox c && c.getUserData() instanceof String).findFirst().orElseThrow());
        Person.reachable(says);
        Label preview = (Label) FxWait.fx(() -> Present.of(sheet.lookup(".forward-preview")));
        String before = FxWait.fx(preview::getText);
        w.person.press(says);
        FxWait.until("the line the copy says changes", () -> !preview.getText().equals(before));

        int had = svc.messages(TO).size();
        Person.reachable(goButton);
        w.person.press(goButton);
        FxWait.until("the copies arrive", () -> svc.messages(TO).size() > had + 1);
        assertTrue(svc.messages(TO).stream().anyMatch(m -> m.outgoing() && m.body().equals(last.body())));
        Node close = w.control(I18n.t("forwardBar.close"));
        Person.accessible(close);
        w.person.press(close);
        FxWait.until("the bar goes", () -> w.view.lookup(".forward-bar") == null || !w.view.lookup(".forward-bar").isVisible());
    }

    @Test
    @Covers({"timeline/MessageSelection.java:MessageSelection.select.cancel", "timeline/ForwardSheet.java:open.cancel", "key:PICK", "key:PICK_RANGE", "key:END_PICKING"})
    void cancellingEndsPickingAndTheKeysPickAndEndIt() throws Exception {
        PersonWindow w = open();
        List<Message> texts = texts(w);
        Message m = texts.get(texts.size() - 2);
        Rows.choose(w, m, I18n.t("message.forward"));
        Node cancel = w.control(I18n.t("select.cancel"));
        Person.reachable(cancel);
        w.person.press(cancel);
        FxWait.until("picking ends", () -> count(w).isEmpty());

        Rows.choose(w, m, I18n.t("message.forward"));
        w.person.press(go(w));
        Node sheet = w.find(".forward-sheet");
        Node sheetCancel = FxWait.fx(() -> Present.of(sheet.lookup(".secondary-button")));
        Person.reachable(sheetCancel);
        w.person.press(sheetCancel);
        FxWait.until("the sheet goes", () -> w.view.lookup(".forward-sheet") == null);
        w.person.press(cancel);
        FxWait.until("picking ends", () -> count(w).isEmpty());

        // The keyboard: a message picked with the arrows, then Space picks it, Shift+Space a range, Esc ends.
        w.person.press(Rows.bubble(w, texts.getFirst()));
        Rows.choose(w, m, I18n.t("message.forward"));
        String one = count(w);
        w.person.keys(KeyCode.SPACE);
        FxWait.until("Space picks the selected one", () -> !count(w).equals(one) && !count(w).isEmpty());
        String two = count(w);
        w.person.keys(KeyCode.DOWN); // the first message's row is under its day's: up from it there's no message
        w.person.keys(KeyCode.SHIFT, KeyCode.SPACE);
        FxWait.until("Shift+Space picks a range", () -> !count(w).equals(two));
        assertNotEquals(one, count(w));
        w.person.keys(KeyCode.ESCAPE);
        FxWait.until("Esc ends picking", () -> count(w).isEmpty());
    }

    @Test
    @Covers("timeline/ForwardBar.java:ForwardBar.forwardBar.stop")
    void aForwardGoingIsStoppedFromItsBar() throws Exception {
        PersonWindow w = open();
        held = new CompletableFuture<>();
        Message m = texts(w).getLast();
        Rows.choose(w, m, I18n.t("message.forward"));
        w.person.press(go(w));
        ListCell<?> family = (ListCell<?>) w.find("the family's row", n -> n instanceof ListCell<?> c
                && c.getItem() instanceof Forwards.Target t && t.chatId().equals(TO));
        w.person.press(family);
        w.person.press(FxWait.fx(() -> Present.of(w.view.lookup(".forward-sheet .primary-button"))));
        Node stop = w.control(I18n.t("forwardBar.stop"));
        Person.accessible(stop);
        w.person.press(stop);
        // The one going ends first: until it does, the bar says it's stopping and offers nothing to close.
        String stopping = I18n.t("forwardBar.stopping", "\u0001").split("\u0001")[0]; // what it says before where
        FxWait.until("stopping, the one going still on its way", () -> w.view.lookupAll(".forward-bar .label").stream()
                .anyMatch(l -> l instanceof Label t && t.getText() != null && t.getText().startsWith(stopping)));
        Present.of(held).complete(null);
        FxWait.until("stopped: the bar offers to close", () -> w.view.lookupAll(".forward-bar .button").stream()
                .anyMatch(b -> b.isVisible() && I18n.t("forwardBar.close").equals(b.getAccessibleText())));
    }

    @Test
    @Covers("timeline/ForwardSheet.java:Saying.box")
    void aGifThatCameAsAVideoGoesAsAGifWhenItsTickIsOn() throws Exception {
        Core.use(new GifsAsVideos());
        PersonWindow w = open();
        Rows.choose(w, texts(w).getLast(), I18n.t("message.forward"));
        w.person.press(go(w));
        ListCell<?> family = (ListCell<?>) w.find("the family's row", n -> n instanceof ListCell<?> c
                && c.getItem() instanceof Forwards.Target t && t.chatId().equals(TO));
        w.person.press(family);
        CheckBox gifs = (CheckBox) w.find("the GIFs tick", n -> n instanceof CheckBox c && I18n.t("forward.gifs").equals(c.getText()));
        Person.reachable(gifs);
        assertFalse(FxWait.fx(gifs::isSelected), "off, as the setting is");
        w.person.press(gifs);
        FxWait.until("pressed, it's on", gifs::isSelected);
        int had = svc.messages(TO).size();
        w.person.press(FxWait.fx(() -> Present.of(w.view.lookup(".forward-sheet .primary-button"))));
        FxWait.until("the copy arrives", () -> svc.messages(TO).size() > had);
        assertTrue(asGifs, "it went with its GIFs as GIFs");
    }

    /** Every message a GIF that came as a video, the setting to send them as GIFs off. */
    private static final class GifsAsVideos implements GifConversion {
        @Override public boolean on() { return false; }
        @Override public void setOn(boolean on) { /* the test's: kept nowhere */ }
        @Override public int longestSeconds() { return NONE.longestSeconds(); }
        @Override public void setLongestSeconds(int s) { /* kept nowhere */ }
        @Override public int maxMb() { return NONE.maxMb(); }
        @Override public void setMaxMb(int mb) { /* kept nowhere */ }
        @Override public int largestSide() { return NONE.largestSide(); }
        @Override public void setLargestSide(int px) { /* kept nowhere */ }
        @Override public boolean is(Message m) { return true; }
    }

    @Test
    @Covers({"act:DELETE_FOR_ALL", "timeline/DeleteSheet.java:fill.cancel", "timeline/DeleteSheet.java:ask.next", "timeline/DeleteSheet.java:second.yes"})
    void deletingOneAsksTwiceAndCancelKeepsIt() throws Exception {
        PersonWindow w = open();
        Message mine = Rows.newest(w, ANDRES, m -> m.outgoing() && m.type() == MessageType.TEXT);
        Rows.choose(w, mine, I18n.t("message.deleteForAll"));
        Node sheet = w.find(".delete-sheet");
        Node cancel = FxWait.fx(() -> Present.of(sheet.lookup(".secondary-button")));
        Person.reachable(cancel);
        w.person.press(cancel);
        FxWait.until("cancelled, the sheet goes", () -> w.view.lookup(".delete-sheet") == null);
        assertFalse(mine.deleted());

        Rows.choose(w, mine, I18n.t("message.deleteForAll"));
        Button danger = (Button) w.find(".delete-sheet .danger-button");
        Person.reachable(danger);
        w.person.press(danger);
        assertFalse(mine.deleted(), "asked again first");
        w.person.press(w.find(".delete-sheet .danger-button"));
        FxWait.until("deleted for everyone", mine::deleted);
    }

    @Test
    @Covers("act:DELETE_SEVERAL")
    void deletingSeveralPicksThenAsksTwice() throws Exception {
        PersonWindow w = open();
        Message mine = Rows.newest(w, ANDRES, m -> m.outgoing() && m.type() == MessageType.TEXT);
        Rows.choose(w, mine, I18n.t("message.deleteSeveral"));
        Node delete = go(w);
        assertTrue(FxWait.fx(() -> delete.getStyleClass().contains("danger-button")), "the bar deletes, in red");
        w.person.press(delete);
        w.person.press(w.find(".delete-sheet .danger-button"));
        w.person.press(w.find(".delete-sheet .danger-button"));
        FxWait.until("deleted", mine::deleted);
        FxWait.until("picking ended", () -> count(w).isEmpty());
        assertEquals("", count(w));
    }
}

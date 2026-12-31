package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Forwards;
import app.unichat.model.Message;
import app.unichat.service.ScriptedChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ToggleButton;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Capturar conversación…" as a person does it: the stretch picked with the pointer between its two markers, each end's ✕
 * pressed, then the sheet's every button and choice pressed.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CapturePressUiTest {
    private static final String CHAT = PersonWindow.FAMILY;
    private @Nullable PersonWindow w;
    @TempDir
    @SuppressWarnings("NullAway.Init") // JUnit sets it
    Path dir;

    @BeforeEach
    void open() throws Exception {
        w = PersonWindow.open(new ScriptedChatService(), CHAT);
    }

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow w() {
        return Present.of(w);
    }

    private List<Message> chat() {
        return Rows.messages(w(), CHAT);
    }

    private String count() throws InterruptedException {
        return FxWait.fx(() -> w().view.lookup(".selection-count") instanceof Label l && l.isVisible() ? l.getText() : "");
    }

    /** The button or choice of the capture sheet that says {@code key}'s text. */
    private Node inSheet(String key) throws InterruptedException {
        Node sheet = w().find(".capture-sheet");
        String text = I18n.t(key);
        Node found = w().find("\"" + text + "\" in the capture sheet", n -> n instanceof Labeled l && text.equals(l.getText())
                && n.getStyleClass().stream().noneMatch("label"::equals) && within(n, sheet));
        w().person.scrollTo(found); // the sheet is taller than the window: its buttons scrolled into sight first
        return found;
    }

    private static boolean within(Node n, Node of) {
        for (Node p = n; p != null; p = p.getParent()) if (p == of) return true;
        return false;
    }

    /** The last three messages picked between the markers, with the pointer: the menu on the first, a press on the last. */
    private void pickLastThree() throws InterruptedException {
        List<Message> all = chat();
        Rows.choose(w(), all.get(all.size() - 3), I18n.t("message.capture"));
        assertEquals(I18n.n("select.rangeCount", 1), count(), "the first is both ends");
        w().person.press(Rows.bubble(w(), all.getLast()));
        FxWait.until("a press sets the other end", () -> count().equals(I18n.n("select.rangeCount", 3)));
    }

    @Test
    @Covers({"act:CAPTURE", "timeline/RangeMarkers.java:marker.select.rangeRemove", "timeline/MessageSelection.java:showEnds.iconButton"})
    void theStretchIsPickedWithThePointerAndEachEndTakenAwayAndPutBack() throws Exception {
        pickLastThree();
        List<Message> all = chat();
        Node startX = w().find(".range-marker-start .button");
        Person.accessible(startX);
        w().person.press(startX);
        FxWait.until("the start taken away: the end alone", () -> count().equals(I18n.n("select.rangeCount", 1)));
        w().person.press(Rows.bubble(w(), all.get(all.size() - 3)));
        FxWait.until("put back", () -> count().equals(I18n.n("select.rangeCount", 3)));

        // The strip under the header has the same ✕, for the keyboard: Tab reaches it.
        Node endX = FxWait.fx(() -> w().view.lookupAll(".range-ends .button").stream().reduce((a, b) -> b).orElseThrow());
        Person.reachable(endX);
        w().person.press(endX);
        FxWait.until("the end taken away", () -> count().equals(I18n.n("select.rangeCount", 1)));
    }

    @Test
    @Covers({"timeline/CaptureSheet.java:open.capture.footerOption", "timeline/CaptureSheet.java:start.capture.long", "timeline/CaptureSheet.java:start.capture.phone",
            "timeline/CaptureSheet.java:open.capture.copy", "timeline/CaptureSheet.java:open.capture.save", "timeline/CaptureSheet.java:start.info.close"})
    void theSheetsChoicesRemakeItAndItIsCopiedSavedAndClosed() throws Exception {
        pickLastThree();
        w().person.press(FxWait.fx(() -> ((javafx.scene.Parent) Present.of(w().view.lookup(".selection-bar"))).getChildrenUnmodifiable().getLast()));
        Node sheet = w().find(".capture-sheet");
        FxWait.until("ready", () -> statusIs(sheet, "capture.ready"));

        CheckBox footer = (CheckBox) inSheet("capture.footerOption");
        Person.reachable(footer);
        w().person.press(footer);
        assertFalse(FxWait.fx(footer::isSelected), "no footer now");
        FxWait.until("made again, ready", () -> statusIs(sheet, "capture.ready"));

        ToggleButton phone = (ToggleButton) inSheet("capture.phone");
        ToggleButton lon = (ToggleButton) inSheet("capture.long");
        Person.reachable(phone);
        w().person.press(phone);
        FxWait.until("pieces chosen", () -> phone.isSelected() && !lon.isSelected());
        Person.reachable(lon);
        w().person.press(lon);
        FxWait.until("one long one again", () -> lon.isSelected() && !phone.isSelected());

        Node copy = inSheet("capture.copy");
        Person.reachable(copy);
        w().person.press(copy);
        FxWait.until("said copied", () -> toast().startsWith(I18n.t("capture.copied.one")));

        FxWait.onFx(() -> Present.of(w().view.thread().captureSheet()).useFolderChooser(x -> dir.toFile()));
        Node save = inSheet("capture.save");
        Person.reachable(save);
        w().person.press(save);
        FxWait.until("saved in the folder chosen", () -> {
            try (var s = Files.list(dir)) {
                return s.anyMatch(p -> p.toString().endsWith(".png"));
            }
        });

        Node close = inSheet("info.close");
        Person.reachable(close);
        w().person.press(close);
        FxWait.until("the sheet goes", () -> w().view.lookup(".capture-sheet") == null);
    }

    @Test
    @Covers({"timeline/CaptureSheet.java:open.capture.sendToChats", "timeline/CaptureSheet.java:chooseChats.capture.back", "timeline/CaptureSheet.java:chooseChats.capture.send"})
    void itIsSentToAChatChosenAfterGoingBackOnce() throws Exception {
        pickLastThree();
        w().person.press(FxWait.fx(() -> ((javafx.scene.Parent) Present.of(w().view.lookup(".selection-bar"))).getChildrenUnmodifiable().getLast()));
        Node sheet = w().find(".capture-sheet");
        FxWait.until("ready", () -> statusIs(sheet, "capture.ready"));
        Node send = inSheet("capture.sendToChats");
        Person.reachable(send);
        w().person.press(send);
        Node back = inSheet("capture.back");
        Person.reachable(back);
        w().person.press(back);
        FxWait.until("the preview back", () -> statusIs(sheet, "capture.ready"));

        w().person.press(inSheet("capture.sendToChats"));
        String to = "!andres:demo";
        ListCell<?> andres = (ListCell<?>) w().find("Andrés' row", n -> n instanceof ListCell<?> c
                && c.getItem() instanceof Forwards.Target t && t.chatId().equals(to));
        w().person.press(andres);
        Node go = inSheet("capture.send");
        FxWait.until("a chat chosen", () -> !go.isDisabled());
        Person.reachable(go);
        int before = Rows.messages(w(), to).size();
        w().person.press(go);
        FxWait.until("the picture goes to it", () -> Rows.messages(w(), to).size() == before + 1);
        assertTrue(Rows.messages(w(), to).getLast().outgoing());
    }

    private boolean statusIs(Node sheet, String key) {
        String start = I18n.n(key, 1).split(":")[0];
        return sheet.lookupAll(".label").stream().anyMatch(n -> n instanceof Label l && l.getText() != null && l.getText().startsWith(start));
    }

    private String toast() {
        return w().view.lookup(".toast") instanceof Label l && l.isVisible() && l.getText() != null ? l.getText() : "";
    }
}

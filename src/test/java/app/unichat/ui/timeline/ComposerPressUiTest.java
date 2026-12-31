package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.RoomFeatures;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static app.unichat.ui.timeline.ComposerHands.box;
import static app.unichat.ui.timeline.ComposerHands.inComposer;
import static app.unichat.ui.timeline.ComposerHands.selected;
import static app.unichat.ui.timeline.ComposerHands.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The message box and its buttons, used as a person does with the pointer and the keyboard (the robot's, on the headless
 * screen): what's written goes, Enter and its friends do what the core binds them to, and what the clip opens stays.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ComposerPressUiTest {
    private @Nullable PersonWindow window;

    @BeforeEach
    void open() throws Exception {
        window = PersonWindow.open();
    }

    @AfterEach
    void close() throws Exception {
        if (window != null) window.close();
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    /** The pointer on the box and the keyboard in it, as a person starts writing. */
    private TextArea writeIn() throws InterruptedException {
        TextArea box = box(w());
        p().press(box);
        FxWait.until("the box has the keyboard", box::isFocused);
        return box;
    }

    @Test
    @Covers({"timeline/Composer.java:Composer.composer.send", "key:SEND", "key:NEW_LINE"})
    void whatsWrittenGoesWithTheButtonOrEnterAndShiftEnterBreaksTheLine() throws Exception {
        TextArea box = writeIn();
        p().type("hola");
        Node send = inComposer(w(), ".composer-row .send-button");
        Person.reachable(send);
        p().press(send);
        ComposerHands.untilSent(w(), "hola");
        assertEquals("", text(box), "the box empties once it's sent");

        p().type("uno");
        p().keys(KeyCode.SHIFT, KeyCode.ENTER);
        p().type("dos");
        assertEquals("uno\ndos", text(box), "Shift+Enter breaks the line, nothing goes");
        p().keys(KeyCode.ENTER);
        ComposerHands.untilSent(w(), "uno\ndos");
        assertEquals("", text(box));
    }

    @Test
    @Covers({"key:TYPE_INTO_COMPOSER", "key:FOCUS_COMPOSER", "key:PASTE_INTO_CHAT"})
    void outsideTheBoxALetterWritesInItTheShortcutGoesToItAndPastesIntoIt() throws Exception {
        TextArea box = box(w());
        // A message pressed: the keyboard on the messages, the chat still open (a chat's row pressed opens it, which gives
        // the box the keyboard).
        Node row = newestMessage();
        p().press(row);
        FxWait.until("the box lost the keyboard", () -> !box.isFocused());
        p().type("x");
        FxWait.until("the letter in the box", () -> "x".equals(box.getText()));
        assertTrue(FxWait.fx(box::isFocused), "with the keyboard there to go on");

        p().press(row);
        FxWait.until("the box lost the keyboard", () -> !box.isFocused());
        p().shortcut(KeyCode.L);
        FxWait.until("⌘L: the box has the keyboard", box::isFocused);

        p().press(row);
        FxWait.until("the box lost the keyboard", () -> !box.isFocused());
        FxWait.onFx(() -> {
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, "pegado"));
        });
        p().shortcut(KeyCode.V);
        FxWait.until("⌘V pastes into the box", () -> box.getText().endsWith("pegado"));
    }

    /** The newest message's row of the open chat. */
    private Node newestMessage() throws InterruptedException {
        w().find(".timeline .row-cell");
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> {
            Node last = null;
            for (Node n : w().view.lookupAll(".timeline .row-cell")) {
                if (n instanceof javafx.scene.control.ListCell<?> c && c.getItem() instanceof app.unichat.api.Timeline.MessageRow
                        && (last == null || ((javafx.scene.control.ListCell<?>) last).getIndex() < c.getIndex())) last = n;
            }
            return last;
        }));
    }

    @Test
    @Covers({"key:EDIT_LAST", "key:CANCEL_MODE", "timeline/Composer.java:Composer.composer.cancelEsc"})
    void upEditsTheLastSentAndEscOrTheCrossLeavesIt() throws Exception {
        TextArea box = writeIn();
        p().type("para editar");
        p().keys(KeyCode.ENTER);
        ComposerHands.untilSent(w(), "para editar");
        Message mine = Present.of(ComposerHands.sent(w(), "para editar"));
        FxWait.until("it reached the server", () -> mine.status() != MessageStatus.SENDING);

        p().keys(KeyCode.UP);
        FxWait.until("↑ in the empty box: the last one sent, to edit", () -> "para editar".equals(box.getText()));
        assertFalse(ComposerHands.banner(w()).isEmpty(), "the banner says it's an edit");
        p().keys(KeyCode.ESCAPE);
        FxWait.until("Esc leaves the edit", () -> ComposerHands.bannerNow(w()).isEmpty());
        assertEquals("", text(box), "and empties the box");

        p().keys(KeyCode.UP);
        FxWait.until("editing again", () -> !ComposerHands.bannerNow(w()).isEmpty());
        Node cross = ComposerHands.bannerClose(w());
        Person.accessible(cross);
        p().press(cross);
        FxWait.until("the ✕ leaves the edit", () -> ComposerHands.bannerNow(w()).isEmpty());
        assertEquals("", text(box));
    }

    @Test
    @Covers({"key:SELECT_LINE_UP", "key:SELECT_LINE_DOWN"})
    void shiftUpAndDownSelectALineAtATime() throws Exception {
        TextArea box = writeIn();
        p().type("uno");
        p().keys(KeyCode.SHIFT, KeyCode.ENTER);
        p().type("dos");
        p().keys(KeyCode.SHIFT, KeyCode.UP);
        assertEquals("dos", selected(box), "first to the start of the caret's line");
        p().keys(KeyCode.UP); // the caret on the first line, nothing selected
        p().keys(KeyCode.HOME);
        assertEquals(0, (int) FxWait.fx(box::getCaretPosition));
        p().keys(KeyCode.SHIFT, KeyCode.DOWN);
        assertEquals("uno", selected(box), "first to the end of the caret's line");
    }

    /** The core binds these on a Mac only (⇧⌘↑, ⇧⌘↓): elsewhere Ctrl+Shift+Home/End are the box's own. */
    @Test
    @Covers({"key:SELECT_TO_START", "key:SELECT_TO_END"})
    void shiftShortcutUpAndDownSelectToTheTextsEnds() throws Exception {
        assumeTrue(MainView.MAC, "bound by the core on a Mac only");
        TextArea box = writeIn();
        p().type("uno");
        p().keys(KeyCode.SHIFT, KeyCode.ENTER);
        p().type("dos");
        p().shortcut(KeyCode.SHIFT, KeyCode.UP);
        assertEquals("uno\ndos", selected(box), "from the caret to the start");
        p().keys(KeyCode.LEFT); // to the start, nothing selected
        p().shortcut(KeyCode.SHIFT, KeyCode.DOWN);
        assertEquals("uno\ndos", selected(box), "from the start to the end");
    }

    @Test
    @Covers({"key:BOLD", "key:UNDERLINE", "key:STRIKE"})
    void theFormatKeysWrapWhatsSelectedAsTheCoreDoes() throws Exception {
        FxWait.onFx(() -> Present.of(w().svc.chat(PersonWindow.FAMILY)).setFeatures(RoomFeatures.parse(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("{\"formatting\":{\"bold\":2,\"italic\":2,\"strikethrough\":2,\"underline\":2}}"))));
        app.unichat.api.MessageBox core = app.unichat.service.WindowViews.of(w().svc).composing().box("format-press");
        for (FormatKey k : java.util.List.of(new FormatKey("BOLD", java.util.List.of(KeyCode.B)), new FormatKey("UNDERLINE", java.util.List.of(KeyCode.U)),
                new FormatKey("STRIKE", java.util.List.of(KeyCode.SHIFT, KeyCode.X)))) {
            TextArea box = writeIn();
            FxWait.onFx(box::clear);
            p().type("hola mundo");
            for (int i = 0; i < "mundo".length(); i++) p().keys(KeyCode.SHIFT, KeyCode.LEFT);
            assertEquals("mundo", selected(box));
            p().shortcut(k.keys().toArray(KeyCode[]::new));
            String expected = core.format(PersonWindow.FAMILY, k.id(), "hola mundo", 5, 10).text();
            assertNotEquals("hola mundo", expected, k.id() + " is offered in this chat");
            assertEquals(expected, text(box), k.id() + "'s key");
        }
    }

    /** A format the core names, and the keys (after the shortcut) that ask for it. */
    private record FormatKey(String id, java.util.List<KeyCode> keys) {}

    @Test
    @Covers("timeline/Composer.java:Composer.composer.attach")
    void theClipsMenuStaysWhileThePointerGoesToItAndEscClosesIt() throws Exception {
        Node clip = w().control(app.unichat.support.I18n.t("composer.attach"));
        Person.reachable(clip);
        Person.Opened menu = p().opens(clip).staysWhilePointerLeaves();
        assertTrue(FxWait.fx(menu::texts).contains(app.unichat.support.I18n.t("composer.attach.file")), String.valueOf(FxWait.fx(menu::texts)));
        menu.dismiss();
    }

    @Test
    @Covers("timeline/Composer.java:Composer.composer.mediaPanel")
    void theFaceOpensTheMediaPanelAndClosesItAgain() throws Exception {
        Node face = w().control(app.unichat.support.I18n.t("composer.mediaPanel"));
        Person.reachable(face);
        p().press(face);
        FxWait.until("the side panel on a media tab", () -> panelShown() && !profileShown());
        p().press(face);
        FxWait.until("pressed again, it closes", () -> !panelShown());
    }

    private boolean panelShown() {
        Node panel = Present.of(window).view.lookup(".side-panel");
        return panel != null && panel.getScene() != null && panel.isVisible();
    }

    private boolean profileShown() {
        Node info = Present.of(window).view.lookup(".side-panel .info-pane");
        return info != null && info.isVisible();
    }

    @Test
    @Covers("timeline/Composer.java:acceptDrops.target.setOnDragDropped")
    void aFileDroppedOnTheBoxGoesToTheOpenChat() throws Exception {
        java.nio.file.Path file = java.nio.file.Files.createTempFile(app.unichat.settings.Settings.dataDir(), "soltado", ".txt");
        java.nio.file.Files.writeString(file, "hola");
        Drops.Dropped d = Drops.of(w().find(".composer"), java.util.List.of(file.toFile()));
        assertTrue(d.accepted(), "a drag with files over the box is taken");
        assertTrue(d.completed(), "and the drop is said done");
        String name = String.valueOf(file.getFileName());
        FxWait.until("the file reaches the chat",
                () -> w().svc.messages(PersonWindow.FAMILY).stream().anyMatch(m -> name.equals(m.fileName())));
    }

    @Test
    void theBoxSaysWhatItIs() throws Exception {
        assertNotNull(box(w()));
        Person.reachable(box(w()));
    }
}

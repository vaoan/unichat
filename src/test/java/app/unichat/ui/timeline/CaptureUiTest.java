package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MockChatService;
import app.unichat.support.PathParts;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import java.io.IOException;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Capturar conversación…": a stretch picked between two markers (all between them in, none left out; each end moved,
 * taken away and put back), then a picture of it as the chat draws it, sent to a chat, saved or copied.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CaptureUiTest {
    private static final String CHAT = "!family:demo";
    private Demo svc;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it on the FX thread
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it on the FX thread
    private MainView view;
    private ThreadPane thread;
    @TempDir
    Path dir;

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void open() throws Exception {
        svc = new Demo();
        svc.noAutoReplies();
        thread = FxWait.fx(() -> {
            stage = new Stage();
            stage.setOpacity(0);
            view = new MainView(svc, stage, () -> { }, url -> { });
            stage.setScene(new Scene(view, 900, 700));
            stage.show();
            view.openChatId(CHAT);
            return Present.of(find(view));
        });
        FxWait.settled(); // the core opens the chat, then the window draws it
    }

    @AfterEach
    void close() throws Exception {
        svc.stop();
        FxWait.onFx(() -> {
            view.dispose();
            stage.close();
            stage.getScene().setRoot(new javafx.scene.layout.Pane());
        });
    }

    /** The demo, telling the window that a message the test changed changed. */
    private static final class Demo extends MockChatService {
        void changed(String chatId) {
            fireMessages(chatId);
        }

        /** {@code n} older messages from Ana before the chat's own, a minute apart from {@code at}, told. */
        void older(String chatId, int n, java.time.Instant at) {
            List<Message> list = java.util.Objects.requireNonNull(messages.get(chatId), "the demo has the chat");
            List<Message> before = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) before.add(new Message("$older" + i, chatId, "@ana:demo", "Ana", false, at.plusSeconds(60L * i)));
            synchronized (list) {
                list.addAll(0, before);
            }
            fireMessages(chatId);
        }
    }

    private static @Nullable ThreadPane find(Node n) {
        if (n instanceof ThreadPane t) return t;
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            ThreadPane t = find(c);
            if (t != null) return t;
        }
        return null;
    }

    private List<Message> chat() {
        return svc.messages(CHAT);
    }

    @SuppressWarnings("unchecked") // lookup() gives a Node: the list found by its style class is that ListView
    private ListView<app.unichat.api.Timeline.Row> list() throws InterruptedException {
        return FxWait.fx(() -> (ListView<app.unichat.api.Timeline.Row>) thread.lookup(".timeline"));
    }

    /** Space on {@code m}, as a click on it while picking. */
    private void press(Message m) throws InterruptedException {
        ListView<app.unichat.api.Timeline.Row> l = list();
        FxWait.onFx(() -> {
            select(l, m);
            l.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
        });
    }

    /** {@code m}'s row selected in {@code l}, as the keyboard does. FX thread. */
    private static void select(ListView<app.unichat.api.Timeline.Row> l, Message m) {
        for (int i = 0; i < l.getItems().size(); i++) {
            if (l.getItems().get(i) instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(m.id())) l.getSelectionModel().select(i);
        }
    }

    private String count() throws InterruptedException {
        return FxWait.fx(() -> ((Label) thread.lookup(".selection-count")).getText());
    }

    private void start(Message m) throws InterruptedException {
        MenuItem capture = FxWait.fx(() -> thread.actions().messageMenu(m).getItems().stream()
                .filter(i -> "Capturar conversación…".equals(i.getText())).findFirst().orElseThrow());
        FxWait.onFx(capture::fire);
    }

    private List<String> ends() throws InterruptedException {
        FxWait.settled();
        return FxWait.fx(() -> thread.lookupAll(".range-end-label").stream().map(n -> ((Label) n).getText()).toList());
    }

    @Test
    void aStretchIsEverythingBetweenItsTwoMarkers() throws Exception {
        List<Message> all = chat();
        Message a = all.get(all.size() - 6);
        Message b = all.get(all.size() - 4);
        Message c = all.get(all.size() - 2);
        start(b);
        assertEquals("Capturando 1 mensaje", count(), "the first is both ends");
        FxWait.settled();
        assertTrue(FxWait.fx(() -> thread.lookup(".range-marker-start") != null && thread.lookup(".range-marker-end") != null),
                "its markers: «Desde aquí» and «Hasta aquí»");
        press(c);
        assertEquals("Capturando 3 mensajes", count(), "everything between: nothing left out");
        FxWait.settled();
        assertEquals(3, (long) FxWait.fx(() -> thread.lookupAll(".row-cell").stream()
                .filter(n -> n.getPseudoClassStates().contains(MessageSelection.PICKED)).count()), "and drawn as one band");
        press(a);
        assertEquals("Capturando 5 mensajes", count());
        press(b); // inside: the nearer end comes to it
        assertEquals("Capturando 3 mensajes", count(), "from b to c now: the middle can't be left out, only the ends move");
        assertEquals(2, ends().size(), "both ends said under the header, each with its ✕");
    }

    @Test
    void anEndTakenAwayIsPutBackByTheNextClick() throws Exception {
        List<Message> all = chat();
        Message a = all.get(all.size() - 5);
        Message b = all.get(all.size() - 2);
        start(a);
        press(b);
        Button removeEnd = FxWait.fx(() -> thread.lookupAll(".range-ends .button").stream().map(n -> (Button) n)
                .filter(x -> x.getAccessibleText().startsWith("Quitar «Hasta:")).findFirst().orElseThrow());
        FxWait.onFx(removeEnd::fire);
        assertEquals("Capturando 1 mensaje", count(), "its start alone");
        assertEquals(1, ends().size());
        press(all.get(all.size() - 3));
        assertEquals("Capturando 3 mensajes", count(), "the end is back where clicked");
    }

    private Node sheet() throws InterruptedException {
        return FxWait.fx(() -> stage.getScene().getRoot().lookup(".capture-sheet"));
    }

    private void captureLast(int n) throws InterruptedException {
        List<Message> all = chat();
        // The window shows new messages a moment later (MainView paces its redraws), and one still going out can't be an
        // end (its id is a temporary one): pick once the newest is listed as sent in the window's own copy, which over the
        // wire hears it after the core does.
        FxWait.until("the newest is listed and sent", () -> FxWait.fx(() -> list().getItems().stream()
                .anyMatch(r -> r instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(all.getLast().id())
                        && mr.message().status() != app.unichat.model.MessageStatus.SENDING)));
        start(all.get(all.size() - n));
        press(all.getLast());
        Button go = FxWait.fx(() -> thread.lookupAll(".selection-bar .button").stream().map(x -> (Button) x)
                .filter(x -> "Capturar…".equals(x.getText())).findFirst().orElseThrow());
        FxWait.onFx(go::fire);
        FxWait.until("the capture is ready", () -> FxWait.fx(() -> sheet() != null && !sheet().lookupAll(".capture-picture").isEmpty()));
    }

    private List<ImageView> pictures() throws InterruptedException {
        return FxWait.fx(() -> sheet().lookupAll(".capture-picture").stream().map(n -> (ImageView) n).toList());
    }

    @Test
    void oneLongPictureOrPiecesAPhonesScreenTall() throws Exception {
        for (int i = 0; i < 10; i++) svc.sendText(CHAT, "mensaje número " + i + " con algo de texto para que ocupe su lugar", null).get();
        captureLast(14);
        assertEquals(1, pictures().size(), "one long picture to start");
        double whole = FxWait.fx(() -> pictures().getFirst().getImage().getHeight());
        ToggleButton phone = FxWait.fx(() -> sheet().lookupAll(".toggle-button").stream().map(n -> (ToggleButton) n)
                .filter(t -> "Varias para teléfono".equals(t.getText())).findFirst().orElseThrow());
        FxWait.onFx(phone::fire);
        List<ImageView> pieces = pictures(); // shown small: 380 wide, each a phone's screen tall
        assertTrue(pieces.size() > 1, "a dozen messages are more than a screen: " + pieces.size() + " pieces of " + whole
                + " (" + FxWait.fx(() -> ((Label) sheet().lookup(".sheet-title")).getText()) + ")");
        double width = pieces.getFirst().getImage().getWidth();
        for (ImageView p : pieces) assertEquals(width * 16 / 9, p.getImage().getHeight(), 2, "all one size");
        assertTrue(pieces.size() * width * 16 / 9 >= whole, "nothing lost");
    }

    @Test
    void itGoesToTheChatsChosenAsPhotosInOrder() throws Exception {
        captureLast(3);
        Button send = FxWait.fx(() -> sheet().lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> "Enviar a un chat…".equals(b.getText())).findFirst().orElseThrow());
        FxWait.onFx(send::fire);
        int before = svc.messages("!mom:demo").size();
        FxWait.onFx(() -> {
            ListView<?> chats = (ListView<?>) sheet().lookup(".forward-chats");
            for (int i = 0; i < chats.getItems().size(); i++) {
                if (((app.unichat.api.Forwards.Target) chats.getItems().get(i)).chatId().equals("!mom:demo")) chats.getSelectionModel().select(i);
            }
            chats.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, " ", " ", KeyCode.SPACE, false, false, false, false));
            ((Button) sheet().lookupAll(".button").stream().filter(b -> "Enviar".equals(((Button) b).getText())).findFirst().orElseThrow()).fire();
        });
        FxWait.until("the picture went", () -> svc.messages("!mom:demo").size() == before + 1);
        Message sent = svc.messages("!mom:demo").getLast();
        assertEquals(MessageType.FILE, sent.type(), "one long picture goes whole, as a document: as a photo it was shrunk to a strip");
        assertTrue(sent.outgoing());
    }

    @Test
    void itCanBeSavedToAFolder() throws Exception {
        savesToAFolder();
    }

    private void savesToAFolder() throws InterruptedException {
        captureLast(3);
        FxWait.onFx(() -> Present.of(thread.captureSheet()).useFolderChooser(w -> dir.toFile()));
        Button save = FxWait.fx(() -> sheet().lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> "Guardar…".equals(b.getText())).findFirst().orElseThrow());
        FxWait.onFx(save::fire);
        // A failed save says so in a toast: waited for too, or the test runs to JUnit's limit without a word.
        FxWait.until("saved, or its failure said", () -> failureSaid() != null || saved());
        org.junit.jupiter.api.Assertions.assertNull(FxWait.fx(this::failureSaid), "the capture wasn't saved");
    }

    private boolean saved() throws IOException {
        try (var s = Files.list(dir)) {
            return s.anyMatch(p -> PathParts.name(p).startsWith("Conversación ") && p.toString().endsWith(".png"));
        }
    }

    private @Nullable String failureSaid() {
        return stage.getScene().getRoot().lookup(".toast") instanceof Label t && t.isVisible()
                && t.getText() != null && t.getText().startsWith("No se pudo hacer la captura") ? t.getText() : null;
    }

    @Test
    void itsMenuStartsItFromAnyMessage() throws Exception {
        Message m = chat().getFirst();
        assertTrue(FxWait.fx(() -> thread.actions().messageMenu(m).getItems().stream()
                .anyMatch(i -> "Capturar conversación…".equals(i.getText()))));
        assertFalse(FxWait.fx(() -> thread.lookup(".range-ends").isVisible()), "nothing picked: no ends to say");
    }

    @Test
    void itCanBeCopied() throws Exception {
        captureLast(3);
        Button copy = FxWait.fx(() -> sheet().lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> "Copiar".equals(b.getText())).findFirst().orElseThrow());
        FxWait.onFx(copy::fire);
        FxWait.until("on the clipboard: the picture and its file", () -> FxWait.fx(() -> {
            javafx.scene.input.Clipboard c = javafx.scene.input.Clipboard.getSystemClipboard();
            return c.hasImage() && c.hasFiles() && c.getFiles().getFirst().getName().endsWith(".png");
        }));
    }

    @Test
    void theFooterCanBeLeftOut() throws Exception {
        captureLast(3);
        double with = FxWait.fx(() -> pictures().getFirst().getImage().getHeight());
        javafx.scene.control.CheckBox footer = FxWait.fx(() -> (javafx.scene.control.CheckBox) sheet().lookup(".check-box"));
        FxWait.onFx(footer::fire);
        FxWait.until("made again without it", () -> FxWait.fx(() -> !pictures().isEmpty() && pictures().getFirst().getImage().getHeight() < with));
    }

    @Test
    void theMarkersOwnCrossTakesItsEndAwayWithoutTouchingTheMessage() throws Exception {
        List<Message> all = chat();
        start(all.get(all.size() - 3));
        press(all.getLast());
        FxWait.settled();
        FxWait.onFx(() -> { // a real click, through the list's own handling while picking; found in the same turn (a row's)
            Button x = (Button) thread.lookup(".range-marker-end .button");
            javafx.geometry.Bounds b = x.localToScene(x.getBoundsInLocal());
            for (var type : List.of(javafx.scene.input.MouseEvent.MOUSE_PRESSED, javafx.scene.input.MouseEvent.MOUSE_RELEASED,
                    javafx.scene.input.MouseEvent.MOUSE_CLICKED)) {
                Event.fireEvent(x, new javafx.scene.input.MouseEvent(type, 2, 2, b.getCenterX(), b.getCenterY(),
                        javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, false, null));
            }
        });
        assertEquals("Capturando 1 mensaje", count(), "only its start is left");
    }

    /** The core refuses a stretch longer than a capture draws: the button says why, and nothing is drawn nor sheet opened. */
    @Test
    void aStretchOfTooManyMessagesIsRefusedBeforeAnythingIsDrawn() throws Exception {
        java.time.Instant at = chat().getFirst().timestamp().minusSeconds(86_400);
        svc.older(CHAT, app.unichat.api.Timeline.MAX_CAPTURE + 1, at);
        FxWait.until("the older ones are listed", () -> FxWait.fx(() -> list().getItems().size()) > app.unichat.api.Timeline.MAX_CAPTURE);
        List<Message> all = chat();
        start(all.getFirst());
        press(all.getLast());
        FxWait.until("the core counts them all", () -> count().equals("Capturando " + all.size() + " mensajes"));
        FxWait.onFx(() -> ((Button) thread.lookup(".selection-bar .primary-button")).fire());
        FxWait.until("the refusal is said", () -> FxWait.fx(() -> stage.getScene().getRoot().lookup(".toast") instanceof Label t
                && t.isVisible() && app.unichat.support.I18n.t("capture.tooLong", app.unichat.api.Timeline.MAX_CAPTURE).equals(t.getText())));
        assertTrue(FxWait.fx(() -> sheet() == null || !sheet().isVisible()), "no sheet, nothing drawn");
        assertTrue(FxWait.fx(() -> thread.lookup(".selection-count") != null), "still picking: a shorter one can be picked");
    }

    @Test
    void whatsTallerThanAPictureCanBeIsRefusedBeforeItsDrawn() throws Exception {
        List<Message> some = chat().subList(chat().size() - 2, chat().size());
        CompletableFuture<ConversationShot.Shot> f = FxWait.fx(() -> ConversationShot.take(new Label("encabezado"), new app.unichat.service.ThreadRows().build(some, app.unichat.service.PlainRows.around(java.time.ZoneId.systemDefault(), java.time.Instant.now())), mr -> {
            javafx.scene.layout.Region tall = new javafx.scene.layout.Region();
            tall.setPrefHeight(ConversationShot.MAX_HEIGHT_PX / 3.0); // two of them: past the pixels allowed, measured laid out
            return tall;
        }, stage.getScene(), ConversationShot.WIDTH, null, java.time.Duration.ZERO));
        java.util.concurrent.ExecutionException e = org.junit.jupiter.api.Assertions.assertThrows(
                java.util.concurrent.ExecutionException.class, f::get);
        assertInstanceOf(ConversationShot.TooLong.class, e.getCause(), String.valueOf(e.getCause()));
    }

    @Test
    void thePreviewIsASmallCopyNeverTheWholePicture() throws Exception {
        captureLast(3);
        assertEquals(380.0, FxWait.fx(() -> pictures().getFirst().getImage().getWidth()),
                "made small: a long one whole is past what a graphics card shows");
    }

    @Test
    void savingLeavesNoCopyAnywhereElse() throws Exception {
        captureLast(3);
        Path sending = app.unichat.settings.Settings.dataDir().resolve("cache").resolve("sending");
        java.util.Set<String> before = names(sending);
        FxWait.onFx(() -> Present.of(thread.captureSheet()).useFolderChooser(w -> dir.toFile()));
        Button save = FxWait.fx(() -> sheet().lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> "Guardar…".equals(b.getText())).findFirst().orElseThrow());
        FxWait.onFx(save::fire);
        FxWait.until("saved", () -> names(dir).size() == 1);
        assertEquals(before, names(sending), "straight into the folder chosen");
    }

    private static java.util.Set<String> names(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) return java.util.Set.of();
        try (var s = Files.list(folder)) {
            return s.map(PathParts::name).collect(java.util.stream.Collectors.toSet());
        }
    }

    @Test
    void aChatsVeryLongNameStillMakesAFile() throws Exception {
        FxWait.onFx(() -> Present.of(svc.chat(CHAT)).setTitle("😀".repeat(120)));
        savesToAFolder();
    }

    @Test
    void anEndStillGoingOutCantBePicked() throws Exception {
        // A message of the chat marked as still going out, not one sent here: the demo moves a sent one on to SENT
        // 300 ms later, and in a loaded run the press came after that (the range took 3).
        // Told as the demo tells its own changes: over the wire the window has its own copy, which only hears it so.
        Message going = chat().getLast();
        going.setStatus(app.unichat.model.MessageStatus.SENDING);
        svc.changed(CHAT);
        FxWait.until("the window has it going out", () -> ((ListView<?>) thread.lookup(".timeline")).getItems().stream()
                .anyMatch(r -> r instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(going.id())
                        && mr.message().status() == app.unichat.model.MessageStatus.SENDING));
        start(chat().get(chat().size() - 3));
        press(going);
        assertEquals("Capturando 1 mensaje", count(), "its id is a temporary one: the range would empty when it arrives");
    }

    @Test
    void theStripsCrossLeavesTheKeyboardOnTheMessages() throws Exception {
        List<Message> all = chat();
        start(all.get(all.size() - 3));
        press(all.getLast());
        Button x = FxWait.fx(() -> (Button) thread.lookup(".range-ends .button"));
        FxWait.onFx(() -> {
            x.requestFocus();
            x.fire();
        });
        assertTrue(FxWait.fx(() -> stage.getScene().getFocusOwner() == list()), "not lost with the button rebuilt");
    }

    /**
     * The end's row found, the pointer put on it and its buttons looked at in one turn of the UI thread, as the pointer
     * reaches what's on screen: found in one turn and pointed at in the next, a redraw between them (the whole window drawn
     * again for a look told) left the test holding a row no longer in the list, whose buttons showed as no list's row.
     */
    @Test
    void anEndsRowShowsNoMessageButtonsWhilePicking() throws Exception {
        List<Message> all = chat();
        start(all.get(all.size() - 3));
        press(all.getLast());
        FxWait.settled();
        assertTrue(FxWait.fx(() -> {
            Node line = thread.lookup(".range-marker-end").getParent().getChildrenUnmodifiable().stream()
                    .filter(n -> n instanceof MessageLine).findFirst().orElseThrow();
            Event.fireEvent(line, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_ENTERED, 1, 1, 1, 1,
                    javafx.scene.input.MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
            java.util.Set<Node> bar = line.lookupAll(".hover-actions");
            return !bar.isEmpty() && bar.stream().noneMatch(Node::isVisible);
        }), "picking: a click only picks (its buttons there, hidden)");
    }

    /** The row selected as picking starts (its buttons shown, as a selected row's are) hides them at once, before any pick. */
    @Test
    void theSelectedRowsButtonsGoAsPickingStarts() throws Exception {
        List<Message> all = chat();
        Message m = all.get(all.size() - 3);
        ListView<app.unichat.api.Timeline.Row> l = list();
        FxWait.onFx(() -> select(l, m));
        FxWait.settled();
        assertTrue(FxWait.fx(this::selectedRowsButtonsShow), "a selected row shows its buttons");
        start(m); // the menu key on it: "Capturar conversación…"
        assertFalse(FxWait.fx(this::selectedRowsButtonsShow), "picking: a click only picks, the selected row's too");
    }

    /** Whether the selected row's message buttons show. FX thread. */
    private boolean selectedRowsButtonsShow() {
        return thread.lookupAll(".row-cell").stream().filter(n -> n instanceof javafx.scene.control.ListCell<?> c && c.isSelected() && c.isVisible())
                .flatMap(n -> n.lookupAll(".hover-actions").stream()).anyMatch(Node::isVisible);
    }

    @Test
    void itsHeaderNamesTheNetworkAndHowManyNeverTheAccount() throws Exception {
        app.unichat.model.Chat c = Present.of(FxWait.fx(() -> svc.chat(CHAT)));
        String onScreen = FxWait.fx(() -> ((Label) thread.lookup(".thread-header .thread-subtitle")).getText());
        assertTrue(onScreen.contains("+57"), "the window's header shows the account it's on: " + onScreen);
        String captured = FxWait.fx(() -> ((Label) thread.captureHeader(c).lookup(".thread-subtitle")).getText());
        assertEquals("WhatsApp · " + c.members().size() + " participantes", captured, "no phone number of one's own, no «silenciado»");
    }

    @Test
    void itsPiecesEndAfterAMessageNeverAfterADaysLine() throws Exception {
        List<Message> some = chat().subList(chat().size() - 4, chat().size());
        ConversationShot.Shot shot = FxWait.fx(() -> ConversationShot.take(new Label("encabezado"), new app.unichat.service.ThreadRows().build(some, app.unichat.service.PlainRows.around(java.time.ZoneId.systemDefault(), java.time.Instant.now())),
                mr -> new Label(mr.message().body()), stage.getScene(), ConversationShot.WIDTH, null, java.time.Duration.ZERO)).get();
        assertEquals(1 + some.size(), shot.ends().size(), "the header's end and each message's: day lines aren't places to cut");
    }
}

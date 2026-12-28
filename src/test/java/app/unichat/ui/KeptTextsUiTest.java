package app.unichat.ui;

import app.unichat.support.Formats;
import app.unichat.api.Preferences;
import app.unichat.api.CloudSync;

import app.unichat.Present;
import app.unichat.model.KeptLine;
import app.unichat.model.SavedText;
import app.unichat.model.Message;
import app.unichat.settings.Settings;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.ui.TimelineWindow.CHAT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Older texts the person's computers kept, above a chat at its start: marked as from the other computer, text only,
 * never a message (no menu, reply, reaction, forwarding or capture), never unread, and the list stays where it was.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class KeptTextsUiTest {
    private static final String OTHER = "0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";

    @SuppressWarnings("NullAway.Init") // each test sets it before use
    private TimelineWindow w;
    /** Each time the window asked, before when. */
    private final List<Instant> asked = new CopyOnWriteArrayList<>();
    /** The window was closed by the test itself. */
    private boolean closed;
    /** The core's kept texts' source, the test's until this runs. */
    private Runnable savingBack = () -> { };
    /** Other computers' texts arrived: what the core hears for it. */
    private final List<Runnable> arrivals = new CopyOnWriteArrayList<>();
    /** The person's cloud as the core's session has it: its vault names the other computer "Portátil". */
    private final app.unichat.service.FakeCloud cloud = new app.unichat.service.FakeCloud();

    /** Where the core reads what was kept elsewhere, as a window's source of them answered. */
    @FunctionalInterface
    private interface Source {
        CompletableFuture<List<KeptLine>> olderThan(app.unichat.model.Chat chat, Instant before);
    }

    @AfterEach
    void close() throws Exception {
        savingBack.run();
        if (w != null) app.unichat.service.WindowViews.of(w.svc).useSession(null);
        if (w != null && !closed) w.close();
        Settings.get().setFontScale(1.0);
        Settings.get().setHighContrast(Preferences.Mode.SYSTEM);
        Settings.get().setTheme(Preferences.Theme.SYSTEM);
    }

    /** What Andrés said on the other computer {@code days} before the chat's first message here, a minute apart. */
    private List<KeptLine> said(int days, String... texts) throws InterruptedException {
        Instant first = FxWait.fx(() -> w.svc.messages(CHAT).getFirst().timestamp()).minusSeconds(86_400L * days);
        List<KeptLine> out = new java.util.ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            Instant at = first.plusSeconds(60L * i);
            out.add(new KeptLine(new SavedText("$kept" + i, "!otra:servidor", at, at, "Andrés", "@andres:servidor", false, texts[i], false),
                    OTHER));
        }
        return out;
    }

    /** The core's kept texts come from {@code answer}; the other computer is "Portátil". */
    private void keep(CompletableFuture<List<KeptLine>> answer) {
        keep((chat, before) -> {
            asked.add(before);
            return answer;
        }, true);
    }

    /**
     * The core's kept texts come from {@code source}, the session's cloud naming the other computer "Portátil"
     * ({@code named}) or none: as the core in this process reads auto-save and the vault.
     */
    private void keep(Source source, boolean named) {
        cloud.computers = named ? List.of(new app.unichat.api.Computer(OTHER, "Portátil", Instant.now(), List.of())) : List.of();
        app.unichat.service.Saving saving = (app.unichat.service.Saving) java.lang.reflect.Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[] {app.unichat.service.Saving.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "olderThan" -> source.olderThan((app.unichat.model.Chat) args[0], (Instant) args[1]);
                    case "addArrivalListener" -> arrivals.add((Runnable) args[0]);
                    case "removeArrivalListener" -> arrivals.remove(args[0]);
                    default -> method.invoke(app.unichat.service.Saving.NONE, args);
                });
        savingBack.run();
        savingBack = app.unichat.service.Savings.answer(w.svc, saving);
        session(cloud);
    }

    /** The core's session has {@code c} as its cloud from now (null: none), as {@code SessionCore} gives it. */
    private void session(app.unichat.api.@org.jspecify.annotations.Nullable CloudSync c) {
        app.unichat.service.WindowViews.of(w.svc).useSession(new app.unichat.service.FakeSession(c));
    }

    private List<Object> rows() throws InterruptedException { return FxWait.fx(() -> List.copyOf(w.list().getItems())); }

    private void untilShown() throws InterruptedException {
        FxWait.until("the kept texts are listed", () -> w.list().getItems().stream().anyMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow));
        FxWait.settled();
    }

    /** Up to the list's first row by its keys, as a person would (Home on the messages). */
    private void toTop() throws InterruptedException {
        w.listKey(KeyCode.HOME);
        FxWait.until("the header is drawn", () -> w.list().lookup(".kept-title") != null);
    }

    /** The list's drawn rows. */
    private java.util.stream.Stream<ListCell<?>> cells() {
        return w.list().lookupAll(".row-cell").stream().filter(n -> n instanceof ListCell<?>).map(n -> (ListCell<?>) n);
    }

    /** The drawn row of the {@code i}th kept text. */
    private ListCell<?> keptCell(int i) {
        return w.list().lookupAll(".row-cell").stream().filter(n -> n instanceof ListCell<?> c && c.getItem() instanceof app.unichat.api.Timeline.KeptRow k
                && k.id().equals("$kept" + i)).map(n -> (ListCell<?>) n).findFirst().orElseThrow();
    }

    private static String when(Instant at) {
        return Formats.daySeparator(at, Instant.now(), ZoneId.systemDefault()) + " " + Formats.time(at, ZoneId.systemDefault());
    }

    @Test
    void olderTextsShowAboveMarkedFromTheOtherComputer() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        List<KeptLine> kept = said(3, "lo de la semana pasada", "y otra cosa");
        keep(CompletableFuture.completedFuture(kept));
        untilShown();
        assertEquals(FxWait.fx(() -> w.svc.messages(CHAT).getFirst().timestamp()), asked.getLast(),
                "asked for what was said before the chat's first message here");
        List<Object> rows = rows();
        assertEquals(2, ((app.unichat.api.Timeline.KeptHeaderRow) rows.getFirst()).count(), "the header first");
        int firstMessage = rows.indexOf(rows.stream().filter(r -> r instanceof app.unichat.api.Timeline.MessageRow).findFirst().orElseThrow());
        assertTrue(rows.subList(1, 3).stream().allMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow) && firstMessage > 2,
                "the kept rows, above the first message");
        toTop();
        assertEquals("Textos guardados en Portátil", FxWait.fx(() -> ((Label) w.list().lookup(".kept-title")).getText()));
        Node row = FxWait.fx(() -> keptCell(0));
        assertEquals(List.of("Andrés · " + Formats.daySeparator(kept.get(0).text().at(), Instant.now(), ZoneId.systemDefault()),
                        "lo de la semana pasada", Formats.time(kept.get(0).text().at(), ZoneId.systemDefault())),
                FxWait.fx(() -> row.lookupAll(".label").stream().map(n -> ((Label) n).getText()).toList()),
                "who, when and what it said");
        assertEquals(List.of("y otra cosa", Formats.time(kept.get(1).text().at(), ZoneId.systemDefault())),
                FxWait.fx(() -> keptCell(1).lookupAll(".label").stream().map(n -> ((Label) n).getText()).toList()),
                "the same sender a minute later: grouped, as messages are");
    }

    @Test
    void theyCantBeRepliedForwardedReactedOrCaptured() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        keep(CompletableFuture.completedFuture(said(3, "lo de antes")));
        untilShown();
        toTop();
        Map<String, Set<String>> reactions = reactions();
        ListCell<?> cell = FxWait.fx(() -> keptCell(0));
        assertNull(FxWait.fx(() -> cell.lookup(".hover-actions")), "no ⋯ nor the message's buttons");
        FxWait.onFx(() -> {
            w.list().requestFocus();
            w.list().getSelectionModel().select(cell.getIndex());
        });
        for (KeyCode key : List.of(KeyCode.ENTER, KeyCode.SPACE, KeyCode.CONTEXT_MENU, KeyCode.R, KeyCode.E, KeyCode.DIGIT1)) {
            FxWait.onFx(() -> w.list().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", key,
                    false, false, false, false)));
            FxWait.settled();
        }
        FxWait.onFx(() -> {
            javafx.geometry.Bounds b = cell.localToScene(cell.getBoundsInLocal());
            Node at = Present.of(cell.getGraphic());
            Event.fireEvent(at, new javafx.scene.input.ContextMenuEvent(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    b.getMinX() + 20, b.getMinY() + 10, b.getMinX() + 20, b.getMinY() + 10, false, null));
            for (int clicks = 1; clicks <= 2; clicks++) {
                Event.fireEvent(at, new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, b.getMinX() + 20, b.getMinY() + 10, MouseButton.PRIMARY,
                        clicks, false, false, false, false, true, false, false, true, false, false, null));
            }
        });
        FxWait.settled();
        assertFalse(FxWait.fx(this::menuShowing), "no menu by key, right click or double click");
        assertEquals(reactions, reactions(), "no reaction");
        assertFalse(FxWait.fx(() -> w.scene.getRoot().lookup(".composer-banner").isVisible()), "no reply nor edit started");

        Message newest = w.newest();
        w.listKey(KeyCode.END);
        TimelineWindow.fire(w.menuItem(newest, "Reenviar…"));
        FxWait.until("picking to forward", () -> w.scene.getRoot().lookup(".selection-count") != null);
        toTop();
        FxWait.onFx(() -> TimelineWindow.press(keptCell(0), false));
        FxWait.settled();
        assertEquals("1 seleccionado", FxWait.fx(() -> ((Label) w.scene.getRoot().lookup(".selection-count")).getText()),
                "a kept text is never picked to forward");
        FxWait.onFx(() -> w.list().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                KeyCode.ESCAPE, false, false, false, false)));
        FxWait.until("picking ended", () -> w.scene.getRoot().lookup(".selection-bar") == null);

        w.listKey(KeyCode.END);
        TimelineWindow.fire(w.menuItem(newest, "Capturar conversación…"));
        FxWait.until("picking a stretch", () -> w.scene.getRoot().lookup(".selection-count") != null);
        toTop();
        FxWait.onFx(() -> TimelineWindow.press(keptCell(0), false));
        FxWait.settled();
        assertEquals("Capturando 1 mensaje", FxWait.fx(() -> ((Label) w.scene.getRoot().lookup(".selection-count")).getText()),
                "a capture's range never takes one");
    }

    private Map<String, Set<String>> reactions() throws InterruptedException {
        return FxWait.fx(() -> Map.copyOf(w.svc.messages(CHAT).stream().collect(java.util.stream.Collectors.toMap(Message::id,
                m -> Set.copyOf(m.reactions().keySet())))));
    }

    private boolean menuShowing() {
        return javafx.stage.Window.getWindows().stream().anyMatch(x -> x instanceof ContextMenu cm && cm.isShowing()
                && cm.getOwnerNode() != null && cm.getOwnerNode().getScene() == w.scene);
    }

    @Test
    void theyNeverCountAsUnreadAndTheNewestStaysFollowed() throws Exception {
        w = TimelineWindow.open(30);
        int unread = FxWait.<Integer, RuntimeException>fx(() -> Present.of(w.svc.chat(CHAT)).unreadCount());
        double gap = w.untilAtBottom();
        TimelineWindow.Frames frames = w.watch(w.atBottom(gap));
        keep(CompletableFuture.completedFuture(said(3, "uno", "dos", "tres")));
        untilShown();
        frames.stop("the newest message stays at the bottom while they arrive above");
        assertTrue(FxWait.fx(w::followingShown), "\"Al día\": still following");
        assertFalse(FxWait.fx(w::jumpDownShown), "nothing counted as new below");
        assertEquals(unread, (int) FxWait.<Integer, RuntimeException>fx(() -> Present.of(w.svc.chat(CHAT)).unreadCount()), "the chat's unread count unchanged");
    }

    @Test
    void aStrangersHtmlShowsAsPlainText() throws Exception {
        String html = "<b>x</b><img src=\"https://example.com/p.png\"><a href=\"https://example.com\">enlace</a>";
        w = TimelineWindow.open(2, "hola %d");
        keep(CompletableFuture.completedFuture(said(3, html)));
        untilShown();
        toTop();
        ListCell<?> cell = FxWait.fx(() -> keptCell(0));
        assertEquals(html, FxWait.fx(() -> ((Label) cell.lookup(".kept-text")).getText()), "the characters as they came");
        assertTrue(FxWait.fx(() -> cell.lookupAll(".image-view").isEmpty() && cell.lookupAll(".hyperlink").isEmpty()
                && cell.lookupAll(".msg-link").isEmpty()), "no picture, no link");
    }

    @Test
    void theScreenReaderSaysTheyAreKeptCopies() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        List<KeptLine> kept = said(3, "lo de antes");
        keep(CompletableFuture.completedFuture(kept));
        untilShown();
        int first = FxWait.fx(() -> {
            for (int i = 0; i < w.list().getItems().size(); i++) if (w.list().getItems().get(i) instanceof app.unichat.api.Timeline.MessageRow) return i;
            return -1;
        });
        FxWait.onFx(() -> {
            w.list().requestFocus();
            w.list().getSelectionModel().select(first);
        });
        w.listKey(KeyCode.UP); // the chat's first day
        w.listKey(KeyCode.UP);
        assertTrue(FxWait.fx(() -> w.list().getSelectionModel().getSelectedItem() instanceof app.unichat.api.Timeline.KeptRow), "the arrows reach it");
        String said = "Copia guardada en Portátil, Andrés, " + when(kept.getFirst().text().at()) + ": lo de antes";
        assertEquals(said, FxWait.fx(() -> keptCell(0).getAccessibleText()));
        w.listKey(KeyCode.UP);
        assertEquals("Textos guardados en Portátil, 1 texto. Solo el texto, tal como se guardó: no se puede responder, reaccionar ni reenviar.",
                FxWait.fx(() -> cells().filter(c -> c.getItem() instanceof app.unichat.api.Timeline.KeptHeaderRow).map(ListCell::getAccessibleText)
                        .findFirst().orElseThrow()),
                "the header says what they are");
    }

    @Test
    void readingTheChatStaysPutWhenTheyAppear() throws Exception {
        w = TimelineWindow.open(30);
        CompletableFuture<List<KeptLine>> answer = new CompletableFuture<>();
        keep(answer);
        FxWait.until("the window asked", () -> !asked.isEmpty());
        TimelineWindow.Frames frames = w.readingOlder();
        answer.complete(said(3, "uno", "dos\ncon otra línea", "tres"));
        untilShown();
        frames.stop("the message read stays where it is while the kept texts arrive above");
    }

    @Test
    void aReadThatFailsShowsNothingAndTheChatStaysAsItWas() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        List<Object> before = rows();
        CompletableFuture<List<KeptLine>> failed = new CompletableFuture<>();
        keep(failed);
        FxWait.until("the window asked", () -> !asked.isEmpty());
        failed.completeExceptionally(new java.io.IOException("disk gone (test)"));
        FxWait.settled();
        assertEquals(before, rows(), "nothing kept shown, the chat's rows as they were");
        w.untilAtBottom();
    }

    @Test
    void aReadThatFailedIsAskedAgainAtTheNextRedraw() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        List<KeptLine> kept = said(3, "lo de antes");
        keep((chat, before) -> {
            asked.add(before);
            return asked.size() == 1 ? CompletableFuture.failedFuture(new java.io.IOException("disk gone (test)"))
                    : CompletableFuture.completedFuture(kept);
        }, true);
        FxWait.until("the window asked", () -> !asked.isEmpty());
        FxWait.settled();
        w.svc.receive(CHAT, "algo nuevo"); // the chat drawn again, its oldest message the same
        untilShown();
        assertEquals(2, asked.size(), "asked again after the failure");
    }

    @Test
    void textsThatArriveFromTheCloudAreAskedAgain() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        java.util.concurrent.atomic.AtomicReference<List<KeptLine>> there = new java.util.concurrent.atomic.AtomicReference<>(List.of());
        keep((chat, before) -> {
            asked.add(before);
            return CompletableFuture.completedFuture(there.get());
        }, true);
        FxWait.until("the window asked", () -> !asked.isEmpty());
        FxWait.settled();
        there.set(said(3, "llegó de la nube"));
        arrivals.forEach(Runnable::run); // as auto-save tells the core, from the cloud's thread
        untilShown();
    }

    @Test
    void withoutACloudNothingKeptShows() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        keep(CompletableFuture.completedFuture(said(3, "lo de antes")));
        untilShown();
        session(null); // the session's cloud gone
        FxWait.until("the kept texts are gone", () -> w.list().getItems().stream().noneMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow
                || r instanceof app.unichat.api.Timeline.KeptHeaderRow));
    }

    @Test
    void nothingIsAskedWhileTheChatHasOlderHistoryHere() throws Exception {
        w = TimelineWindow.open(30, "mensaje %d", svc -> svc.holdBack(CHAT, 10));
        keep(CompletableFuture.completedFuture(said(3, "uno")));
        FxWait.settled();
        assertTrue(asked.isEmpty(), "\"Cargar mensajes anteriores\" goes first");
        assertTrue(rows().stream().noneMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow || r instanceof app.unichat.api.Timeline.KeptHeaderRow));
        FxWait.onFx(() -> ((javafx.scene.control.Button) w.scene.getRoot().lookup(".older-load")).fire());
        untilShown();
        assertEquals(FxWait.fx(() -> w.svc.messages(CHAT).getFirst().timestamp()), asked.getLast(),
                "at the start, what came before its oldest message now");
    }

    @Test
    void fineAt160PercentInLightDarkAndHighContrast() throws Exception {
        Settings.get().setFontScale(1.6);
        for (Preferences.Theme theme : List.of(Preferences.Theme.LIGHT, Preferences.Theme.DARK)) {
            for (Preferences.Mode contrast : List.of(Preferences.Mode.OFF, Preferences.Mode.ON)) {
                Settings.get().setTheme(theme);
                Settings.get().setHighContrast(contrast);
                String where = theme + (contrast == Preferences.Mode.ON ? " high contrast" : "");
                w = TimelineWindow.open(2, "hola %d");
                closed = false;
                keep(CompletableFuture.completedFuture(said(3, "lo de la semana pasada, con bastante texto para ocupar más de una línea si hace falta")));
                untilShown();
                toTop();
                assertEquals(contrast == Preferences.Mode.ON, FxWait.fx(() -> w.scene.getRoot().getStyleClass().contains("contrast")), where);
                List<Label> labels = FxWait.fx(() -> java.util.stream.Stream.concat(w.list().lookupAll(".kept-header .label").stream(),
                        w.list().lookupAll(".kept-row .label").stream()).map(n -> (Label) n).toList());
                assertTrue(labels.size() >= 4, where + ": " + labels.size());
                for (Label l : labels) {
                    assertFalse(FxWait.fx(l::isTextTruncated), where + ": \"" + l.getText() + "\" is cut");
                    assertTrue(FxWait.fx(() -> l.getFont().getSize() > 10), where + ": the text grew with the setting");
                }
                Label text = FxWait.fx(() -> (Label) w.list().lookup(".kept-text"));
                Region bubble = FxWait.fx(() -> (Region) w.list().lookup(".kept-bubble"));
                double ratio = FxWait.fx(() -> contrast((Color) text.getTextFill(), background(bubble)));
                assertTrue(ratio >= (contrast == Preferences.Mode.ON ? 7 : 4.5), where + ": the text on its bubble, " + ratio + ":1");
                w.close();
                closed = true;
            }
        }
    }

    /** The colour {@code r} is filled with, over the timeline's own where it's see-through. */
    private Color background(Region r) {
        Color c = (Color) r.getBackground().getFills().getLast().getFill();
        Color under = (Color) w.list().getBackground().getFills().getFirst().getFill();
        double a = c.getOpacity();
        return new Color(c.getRed() * a + under.getRed() * (1 - a), c.getGreen() * a + under.getGreen() * (1 - a),
                c.getBlue() * a + under.getBlue() * (1 - a), 1);
    }

    private static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(Color c) {
        return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue());
    }

    private static double linear(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /**
     * A folder under texts/ whose computer the vault doesn't name (planted there by anyone who can write the folder, or
     * the vault not open) shows nothing, not even a line saying it was mine; this computer's own lines still show.
     */
    @Test
    void aTextOfAComputerTheVaultDoesntNameIsNeverShown() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        List<KeptLine> planted = new java.util.ArrayList<>(said(3, "de un desconocido"));
        SavedText t = planted.getFirst().text();
        planted.add(new KeptLine(new SavedText("$mine", t.chatId(), t.at().plusSeconds(60), t.at().plusSeconds(60), "", "@me", true,
                "yo no escribí esto", false), "f00dfeed-0000-4000-8000-000000000000"));
        planted.add(new KeptLine(new SavedText("$here", t.chatId(), t.at().plusSeconds(120), t.at().plusSeconds(120), "Andrés",
                "@andres:servidor", false, "guardado aquí", false), null));
        keep((chat, before) -> {
            asked.add(before);
            return CompletableFuture.completedFuture(planted);
        }, false); // no vault: no computer has a name
        untilShown();
        List<String> shown = rows().stream().filter(r -> r instanceof app.unichat.api.Timeline.KeptRow).map(r -> ((app.unichat.api.Timeline.KeptRow) r).id())
                .toList();
        assertEquals(List.of("$here"), shown, "only this computer's own");
        assertEquals(1, ((app.unichat.api.Timeline.KeptHeaderRow) rows().getFirst()).count(), "the header counts what shows");
        assertEquals("Textos guardados", ((app.unichat.api.Timeline.KeptHeaderRow) rows().getFirst()).title(), "named by no computer");
    }

    /** The same through the app's own wiring: the person's cloud without its vault open names no computer. */
    @Test
    void aPlantedFolderWithoutTheVaultShowsNothing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path file = null;
        try (app.unichat.cloud.VaultFixture account = new app.unichat.cloud.VaultFixture(dir)) {
            account.otherComputerMadeIt(null);
            account.anotherComputer(app.unichat.cloud.VaultFixture.OTHER, "Portátil");
            w = TimelineWindow.open(2, "hola %d");
            app.unichat.model.Chat chat = Present.of(w.svc.chat(CHAT));
            String textId = chat.textKey() == null ? chat.id() : chat.textKey();
            Instant before = FxWait.fx(() -> w.svc.messages(CHAT).getFirst().timestamp());
            Instant at = before.minusSeconds(86_400L * 3);
            java.nio.file.Path folder = java.nio.file.Files.createDirectories(app.unichat.autosave.AutoSave.textsDir()
                    .resolve(app.unichat.cloud.VaultFixture.OTHER));
            file = folder.resolve(app.unichat.support.Hashes.sha256(String.valueOf(textId)).substring(0, 12) + " 2026-11.jsonl");
            java.nio.file.Files.writeString(file, "{\"id\":\"$1\",\"chat\":\"!otra:servidor\",\"at\":\"" + at + "\",\"seen\":\"" + at
                    + "\",\"from\":\"\",\"fromId\":\"@me\",\"mine\":true,\"text\":\"yo no escribí esto\"}\n");
            session(account.cloud());
            FxWait.settled();
            // The texts thread answers in turn: once this question is answered, the window's was too.
            List<KeptLine> there = app.unichat.autosave.AutoSave.of(w.svc).olderThan(chat, before).get();
            assertTrue(there.stream().anyMatch(l -> l.text().id().equals("$1")), "the planted line is read from disk");
            FxWait.settled();
            assertTrue(rows().stream().noneMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow k && k.id().equals("$1")),
                    "never shown, nor named another computer");
        } finally {
            if (file != null) java.nio.file.Files.deleteIfExists(file);
        }
    }

    /** A kept text is drawn and read out at most the core's cap long, cut with "…". */
    @Test
    void aVeryLongTextIsCut() throws Exception {
        w = TimelineWindow.open(2, "hola %d");
        String huge = "a".repeat(50_000);
        keep(CompletableFuture.completedFuture(said(3, huge)));
        untilShown();
        toTop();
        String drawn = FxWait.fx(() -> ((Label) keptCell(0).lookup(".kept-text")).getText());
        assertEquals(4_001, drawn.length(), "4,000 characters and the mark");
        assertTrue(drawn.endsWith("a…"), "cut with …");
        String said = FxWait.fx(() -> keptCell(0).getAccessibleText());
        assertTrue(said.endsWith("a…") && said.length() < 4_200, "read out cut too: " + said.length());
    }

    /**
     * The app's own way: the window given the person's cloud reads what this computer's auto-save keeps (the other
     * computer's files under texts/<machine>/) and names that computer as the vault does.
     */
    @Test
    void theCloudNamesTheComputerAndAutoSaveGivesItsTexts(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path file = null;
        try (app.unichat.cloud.VaultFixture account = new app.unichat.cloud.VaultFixture(dir)) {
            Portatil kept = keptByThePortatil(account, account.otherComputerMadeIt(null));
            file = kept.file();
            Instant at = kept.at();
            String textId = textId();
            // The test data folder is every UI test's, kept between runs: this computer may have kept the demo chat's texts too,
            // as many as earlier runs left above it, so the list goes to its row and only that row is read.
            FxWait.onFx(() -> w.list().scrollTo(w.list().getItems().indexOf(w.list().getItems().stream()
                    .filter(r -> r instanceof app.unichat.api.Timeline.KeptRow k && k.id().equals("$1")).findFirst().orElseThrow())));
            FxWait.until("the Portátil's row is drawn", () -> cells().anyMatch(c -> c.getItem() instanceof app.unichat.api.Timeline.KeptRow k
                    && k.id().equals("$1")));
            String said = FxWait.fx(() -> cells().filter(c -> c.getItem() instanceof app.unichat.api.Timeline.KeptRow k && k.id().equals("$1"))
                    .map(ListCell::getAccessibleText).findFirst().orElse(null));
            assertEquals("Copia guardada en Portátil, Andrés, " + when(at) + ": lo que guardó el portátil", said);
            Instant later = at.plusSeconds(60);
            java.nio.file.Files.writeString(file, "{\"id\":\"$2\",\"chat\":\"!otra:servidor\",\"at\":\"" + later + "\",\"seen\":\"" + later
                    + "\",\"from\":\"Andrés\",\"fromId\":\"@andres:servidor\",\"mine\":false,\"text\":\"y llegó más\"}\n",
                    java.nio.file.StandardOpenOption.APPEND);
            app.unichat.autosave.AutoSave.of(w.svc).textsArrived(Set.of(textId)); // as the cloud tells it
            FxWait.until("what arrived is shown", () -> w.list().getItems().stream()
                    .anyMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow k && k.id().equals("$2")));
        } finally {
            if (file != null) java.nio.file.Files.deleteIfExists(file);
        }
    }

    /** The vault locked here (forgotten on this computer): what another computer kept, shown while it was open, goes at once. */
    @Test
    void aVaultThatLocksTakesTheOtherComputersTextsAway(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path file = null;
        try (app.unichat.cloud.VaultFixture account = new app.unichat.cloud.VaultFixture(dir)) {
            file = keptByThePortatil(account, account.otherComputerMadeIt(null)).file();
            account.cloud().vault().forgetHere().get();
            assertEquals(CloudSync.VaultState.LOCKED, account.cloud().syncNow().get().vault());
            FxWait.until("the other computer's text is gone", () -> w.list().getItems().stream()
                    .noneMatch(r -> r instanceof app.unichat.api.Timeline.KeptRow k && k.id().equals("$1")));
        } finally {
            if (file != null) java.nio.file.Files.deleteIfExists(file);
        }
    }

    private String textId() {
        app.unichat.model.Chat chat = Present.of(w.svc.chat(CHAT));
        return chat.textKey() == null ? chat.id() : chat.textKey();
    }

    /** The other computer's kept text: the file it's in, and when it was said. */
    private record Portatil(java.nio.file.Path file, Instant at) {}

    /**
     * The vault another computer made ({@code code}: its recovery code) open here, naming that computer "Portátil", whose kept text of the open chat ("$1", three days before
     * its first message) is shown through the app's own wiring.
     */
    private Portatil keptByThePortatil(app.unichat.cloud.VaultFixture account, String code)
            throws java.io.IOException, InterruptedException, java.util.concurrent.ExecutionException {
        account.anotherComputer(app.unichat.cloud.VaultFixture.OTHER, "Portátil");
        account.computerFile(app.unichat.cloud.VaultFixture.OTHER, "Portátil", List.of());
        account.openHere(code);
        assertEquals(CloudSync.VaultState.OPEN, account.cloud().syncNow().get().vault());
        w = TimelineWindow.open(2, "hola %d");
        Instant at = FxWait.fx(() -> w.svc.messages(CHAT).getFirst().timestamp()).minusSeconds(86_400L * 3);
        java.nio.file.Path folder = java.nio.file.Files.createDirectories(app.unichat.autosave.AutoSave.textsDir()
                .resolve(app.unichat.cloud.VaultFixture.OTHER));
        java.nio.file.Path file = folder.resolve(app.unichat.support.Hashes.sha256(textId()).substring(0, 12) + " 2026-11.jsonl");
        java.nio.file.Files.writeString(file, "{\"id\":\"$1\",\"chat\":\"!otra:servidor\",\"at\":\"" + at + "\",\"seen\":\"" + at
                + "\",\"from\":\"Andrés\",\"fromId\":\"@andres:servidor\",\"mine\":false,\"text\":\"lo que guardó el portátil\"}\n");
        session(account.cloud());
        untilShown();
        toTop();
        return new Portatil(file, at);
    }
}

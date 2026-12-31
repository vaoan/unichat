package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.MessageBox;
import app.unichat.api.Timeline;
import app.unichat.api.WindowRoles;
import app.unichat.model.Message;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.RolesWith;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The message rows and the box draw what the core says, and decide nothing of their own: whose name shows and in which
 * colour, the quote, "edited" and the time, a business message's buttons, a reaction's count, what a way to attach opens,
 * and the box's mode after sending. The core's roles here say things the window could never have worked out itself.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CoreDrawnRowsUiTest {
    private static final String CHAT = "!andres:demo"; // a chat of two: the window alone would show no name
    private static final Timeline.Look CORES = new Timeline.Look(true, "#123456", false, false,
            new Timeline.Reply("$nowhere", Timeline.Quoted.FETCHED, "Quien citó el núcleo", "Cita del núcleo", "respondiendo al núcleo"),
            "EDITADO-NÚCLEO", "99:99", List.of("Botón del núcleo"));

    /** The buttons over every row, as the core here sends them with the rows: answering only, never reacting. */
    private static final Timeline.HoverBar REPLY_ONLY = new Timeline.HoverBar(false, true);
    /** How many times drawing asked the core for a row's hover bar or pills: never, they come with the rows. */
    private final AtomicInteger askedWhileDrawing = new AtomicInteger();
    /** What reached the service straight from the window: nothing, when the core is asked. */
    private final AtomicInteger toggledByTheWindow = new AtomicInteger();
    private final MockChatService svc = new MockChatService() {
        @Override public CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji) {
            toggledByTheWindow.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        }
    };
    private final List<String> reacted = new CopyOnWriteArrayList<>();
    private final List<String> sent = new CopyOnWriteArrayList<>();
    private @Nullable Stage stage;
    private @Nullable MainView view;

    @AfterEach
    void close() throws Exception {
        svc.stop();
        MainView v = view;
        Stage s = stage;
        FxWait.onFx(() -> {
            if (v != null) v.dispose();
            if (s != null) s.close();
        });
    }

    /** The window over the core's roles, its open chat's rows and pills and its box changed as the core here says them. */
    private ThreadPane open() throws InterruptedException, ReflectiveOperationException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        svc.noAutoReplies();
        Message last = svc.messages(CHAT).getLast();
        last.addReaction("👍", "@andres:demo");
        app.unichat.service.WindowViews.ofItsOwn(svc);
        WindowRoles real = app.unichat.service.WindowSide.roles(svc, "core-drawn");
        Timeline timeline = RolesWith.around(Timeline.class, real.timeline(), (m, args, core) -> switch (m.getName()) {
            case "rows", "rowsOf" -> drawnByTheCore(core.call());
            case "reactions", "hover" -> {
                askedWhileDrawing.incrementAndGet();
                yield core.call();
            }
            case "react" -> {
                Object[] a = Present.of(args);
                reacted.add(a[1] + " " + a[2]);
                yield CompletableFuture.completedFuture(null);
            }
            default -> core.call();
        });
        MessageBox box = RolesWith.around(MessageBox.class, real.messageBox(), (m, args, core) -> switch (m.getName()) {
            case "view" -> {
                MessageBox.BoxView v = (MessageBox.BoxView) Present.of(core.call());
                yield new MessageBox.BoxView(v.chatId(), v.mode(), v.bannerTitle(), v.bannerText(), v.placeholder(), v.a11y(), v.help(),
                        v.micWhenEmpty(), List.of(new MessageBox.Way("cores-own", "Del núcleo", "shield", "", "", List.of(), false, true)),
                        v.formats(), v.recording(), v.statuses());
            }
            case "send" -> { // the core heard it and stays as it is: the window guesses nothing
                sent.add((String) Present.of(args)[1]);
                yield CompletableFuture.completedFuture(null);
            }
            default -> core.call();
        });
        WindowRoles roles = RolesWith.with(RolesWith.with(real, Timeline.class, timeline), MessageBox.class, box);
        ThreadPane thread = FxWait.fx(() -> {
            Stage window = new Stage();
            window.setOpacity(0);
            MainView main = new MainView(svc, window, roles, () -> { }, url -> { });
            stage = window;
            view = main;
            window.setScene(new Scene(main, 1100, 700));
            window.show();
            main.openChatId(CHAT);
            return Present.of(find(main));
        });
        FxWait.until("the rows are drawn", () -> FxWait.fx(() -> !thread.lookupAll(".bubble").isEmpty()));
        return thread;
    }

    /**
     * Each message row as the core here says it: its look the core's (its pills' counts "×7", only answering over it), its
     * revision new so it's drawn so.
     */
    private static List<?> drawnByTheCore(@Nullable Object rows) {
        return ((List<?>) Present.of(rows)).stream().map(r -> r instanceof Timeline.MessageRow mr
                ? new Timeline.MessageRow(mr.message(), mr.first(), mr.last(), mr.revision() + 1, mr.content(), CORES.with(REPLY_ONLY,
                        mr.look().reactions().stream().map(p -> new Timeline.Pill(p.reaction(), p.count(), "×7", p.mine(), p.who(), p.a11y())).toList()))
                : r).toList();
    }

    @Test
    void aRowShowsTheCoresNameColourQuoteMetaAndButtons() throws Exception {
        ThreadPane thread = open();
        FxWait.until("the core's name", () -> FxWait.fx(() -> thread.lookupAll(".sender-name").stream()
                .anyMatch(n -> n.getStyle().contains("#123456"))));
        assertTrue(FxWait.fx(() -> texts(thread, ".reply-sender").contains("Quien citó el núcleo")), "who the core says was quoted");
        assertTrue(FxWait.fx(() -> texts(thread, ".reply-text").contains("Cita del núcleo")), "what the core says they said");
        List<String> meta = FxWait.fx(() -> thread.lookupAll(".bubble-meta").stream().flatMap(n -> ((Parent) n).getChildrenUnmodifiable().stream())
                .filter(n -> n instanceof Label).map(n -> ((Label) n).getText()).toList());
        assertTrue(meta.contains("EDITADO-NÚCLEO") && meta.contains("99:99"), "the meta line is the core's: " + meta);
        assertTrue(FxWait.fx(() -> texts(thread, ".business-button").contains("Botón del núcleo")), "the buttons in the core's words");
        assertTrue(FxWait.fx(() -> thread.lookupAll(".row-cell").stream().map(Node::getAccessibleText)
                .anyMatch(t -> t != null && t.contains("respondiendo al núcleo"))), "a screen reader hears the core's words for the quote");
    }

    @Test
    void aPillShowsTheCoresCountAndReactingIsTheCores() throws Exception {
        ThreadPane thread = open();
        FxWait.until("the core's count", () -> FxWait.fx(() -> texts(thread, ".reaction-count").contains("×7")));
        Message last = svc.messages(CHAT).getLast();
        FxWait.onFx(() -> ((Button) Present.of(thread.lookup(".reaction-pill"))).fire());
        FxWait.until("the core was told", () -> reacted.contains(last.id() + " 👍"));
        FxWait.onFx(() -> { var _ = thread.actions().react(last, "🔥"); });
        FxWait.until("a quick one too", () -> reacted.contains(last.id() + " 🔥"));
        assertEquals(0, toggledByTheWindow.get(), "the window never reacts behind the core's back (nor counts)");
    }

    /**
     * The bar over a message and its pills come with its row: drawing them asked the core each time (a slow core froze
     * the window on a row's hover bar, 2026-12-30). Here the core sends answering only, which the chat alone would never
     * say (it takes reactions), and drawing asks it nothing.
     */
    @Test
    void theHoverBarAndPillsAreTheRowsAndDrawingAsksTheCoreNothing() throws Exception {
        ThreadPane thread = open();
        FxWait.until("the core's count", () -> FxWait.fx(() -> texts(thread, ".reaction-count").contains("×7")));
        FxWait.settled();
        List<String> bar = FxWait.fx(() -> thread.lookupAll(".hover-actions .button").stream().map(Node::getAccessibleText).distinct().toList());
        assertTrue(bar.contains(app.unichat.support.I18n.t("message.reply")), "answering, as the row says: " + bar);
        assertFalse(bar.contains(app.unichat.support.I18n.t("message.react")), "no reacting, as the row says: " + bar);
        assertEquals(0, askedWhileDrawing.get(), "drawing the rows asked the core nothing");
    }

    @Test
    void aWayThatOpensASheetIsTheCoresToSay() throws Exception {
        ThreadPane thread = open();
        AtomicInteger sheets = new AtomicInteger();
        Composer composer = thread.composer();
        FxWait.onFx(() -> composer.setOnProtect(sheets::incrementAndGet));
        Button attach = FxWait.fx(() -> (Button) composer.lookupAll(".button").stream()
                .filter(n -> app.unichat.support.I18n.t("composer.attach").equals(n.getAccessibleText())).findFirst().orElseThrow());
        FxWait.onFx(attach::fire);
        FxWait.onFx(() -> javafx.stage.Window.getWindows().stream().filter(w -> w instanceof ContextMenu cm && cm.isShowing()
                        && cm.getStyleClass().contains("attach-menu")).map(w -> (ContextMenu) w).findFirst().orElseThrow()
                .getItems().stream().filter(i -> "Del núcleo".equals(i.getText())).findFirst().orElseThrow().fire());
        FxWait.until("its sheet opened", () -> sheets.get() == 1);
    }

    @Test
    void afterSendingTheBoxIsInTheModeTheCoreSays() throws Exception {
        ThreadPane thread = open();
        Message theirs = svc.messages(CHAT).stream().filter(m -> !m.outgoing()).reduce((a, b) -> b).orElseThrow();
        Composer composer = thread.composer();
        Node banner = FxWait.fx(() -> Present.of(composer.lookup(".composer-banner")));
        FxWait.onFx(() -> composer.reply(theirs));
        FxWait.until("replying", () -> FxWait.fx(banner::isVisible));
        TextArea input = FxWait.fx(() -> (TextArea) Present.of(composer.lookup(".text-area")));
        FxWait.onFx(() -> {
            input.setText("sí");
            input.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
        FxWait.until("the core heard it", () -> sent.contains("sí"));
        FxWait.settled();
        assertTrue(FxWait.fx(banner::isVisible), "still answering, as the core says: the window doesn't guess it left the mode");
    }

    private static List<String> texts(Parent in, String selector) {
        return in.lookupAll(selector).stream().filter(n -> n instanceof Label).map(n -> ((Label) n).getText()).toList();
    }

    private static @Nullable ThreadPane find(Node n) {
        if (n instanceof ThreadPane t) return t;
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) {
            ThreadPane t = find(c);
            if (t != null) return t;
        }
        return null;
    }
}

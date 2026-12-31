package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Bars.TaskLine;
import app.unichat.model.Message;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.TaskLines;
import app.unichat.service.UploadQueue;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.PersonStage;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bars around the messages and what a message draws to press, pressed as a person does: the way down, the scrollbar
 * dragged, "load older messages", a spoiler's veil, the protection's and the uploads' crosses, and the command bar's
 * "load older chats".
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TimelineBarsPressUiTest {
    private static final String ANDRES = "!andres:demo";
    private final ScriptedChatService svc = new ScriptedChatService();
    private @Nullable PersonWindow opened;
    private @Nullable PersonStage own;

    @AfterEach
    void close() throws Exception {
        try {
            if (opened != null) opened.close();
        } finally {
            PersonStage s = own;
            if (s != null) s.close();
        }
    }

    /** Andrés' chat with more than the window holds, open at its newest. */
    private PersonWindow longChat() throws InterruptedException {
        for (int i = 0; i < 40; i++) svc.receive(ANDRES, "mensaje " + i);
        opened = PersonWindow.open(svc, ANDRES);
        return Present.of(opened);
    }

    private static boolean following(PersonWindow w) {
        Node down = w.view.lookup(".jump-down");
        return down == null || !down.isVisible();
    }

    @Test
    @Covers({"key:TOWARDS_OLDER", "timeline/FollowIndicator.java:FollowIndicator.timeline.jumpDown"})
    void pageUpLeavesTheNewestAndTheWayDownBringsItBack() throws Exception {
        PersonWindow w = longChat();
        assertTrue(FxWait.fx(() -> following(w)), "at the newest");
        w.person.press(Rows.bubble(w, Rows.messages(w, ANDRES).getLast()));
        w.person.keys(KeyCode.PAGE_UP); // the list's first row picked, then a page up
        w.person.keys(KeyCode.PAGE_UP);
        FxWait.until("towards older: the way down shows", () -> !following(w));
        Node down = w.find(".jump-down");
        Person.accessible(down);
        w.person.press(down);
        FxWait.until("back at the newest", () -> following(w));
    }

    @Test
    @Covers({"timeline/TimelineScroll.java:hookScrollBar.sb.addEventFilter", "timeline/TimelineScroll.java:hookScrollBar.sb.addEventFilter#2"})
    void theScrollbarDraggedUpLeavesTheNewestAndStaysWhereLetGo() throws Exception {
        PersonWindow w = longChat();
        Node thumb = FxWait.fx(() -> w.view.lookupAll(".timeline .scroll-bar").stream()
                .filter(n -> n instanceof javafx.scene.control.ScrollBar b && b.getOrientation() == javafx.geometry.Orientation.VERTICAL)
                .map(n -> n.lookup(".thumb")).findFirst().orElseThrow());
        w.person.drag(thumb, 0, -150);
        FxWait.until("dragged up: no longer following", () -> !following(w));
        String top = FxWait.fx(() -> w.view.thread().readingAt());
        FxWait.settled();
        assertEquals(top, FxWait.fx(() -> w.view.thread().readingAt()), "where it was let go, it stays");
        assertTrue(top != null && !top.isEmpty(), "reading an older one: " + top);
    }

    @Test
    @Covers("timeline/OlderBar.java:load")
    void loadOlderMessagesBringsTheChatsPast() throws Exception {
        for (int i = 0; i < 40; i++) svc.receive(ANDRES, "mensaje " + i);
        svc.holdBack(ANDRES, 5);
        opened = PersonWindow.open(svc, ANDRES);
        PersonWindow w = Present.of(opened);
        int had = Rows.messages(w, ANDRES).size();
        Node load = w.find(".older-load");
        Person.reachable(load);
        w.person.press(load);
        FxWait.until("the older ones loaded", () -> Rows.messages(w, ANDRES).size() == had + 5);
    }

    @Test
    @Covers("timeline/HtmlView.java:spoiler.veil")
    void aSpoilersVeilShowsWhatItHides() throws Exception {
        opened = PersonWindow.open(svc, ANDRES);
        PersonWindow w = Present.of(opened);
        String id = svc.receive(ANDRES, (Message m) -> {
            m.setBody("antes secreto después");
            m.setHtml("antes <span data-mx-spoiler>secreto</span> después");
        });
        Message m = Rows.newest(w, ANDRES, x -> x.id().equals(id));
        Node veil = Rows.in(w, m, ".html-spoiler");
        Person.reachable(veil);
        w.person.press(veil);
        FxWait.until("what it hid shows", () -> revealed(w, m));
    }

    /** Revealed, it was kept only in the nodes: the row drawn again (scrolled away and back) had it veiled again. */
    @Test
    void aRevealedSpoilerStaysRevealedWhenItsRowIsDrawnAgain() throws Exception {
        opened = PersonWindow.open(svc, ANDRES);
        PersonWindow w = Present.of(opened);
        String id = svc.receive(ANDRES, (Message m) -> {
            m.setBody("antes secreto después");
            m.setHtml("antes <span data-mx-spoiler>secreto</span> después");
        });
        Message m = Rows.newest(w, ANDRES, x -> x.id().equals(id));
        w.person.press(Rows.in(w, m, ".html-spoiler"));
        FxWait.until("what it hid shows", () -> revealed(w, m));
        for (int i = 0; i < 40; i++) svc.receive(ANDRES, "después " + i); // the list follows them: its row goes out of view
        FxWait.until("its row is out of view", () -> Rows.cell(w, m) == null);
        Rows.show(w, m); // back, with the wheel
        FxWait.until("drawn again, still shown", () -> revealed(w, m));
    }

    private static boolean revealed(PersonWindow w, Message m) {
        javafx.scene.control.ListCell<?> c = Rows.cell(w, m);
        return c != null && c.lookup(".html-spoiler") == null
                && c.lookupAll(".msg-text").stream().anyMatch(n -> n instanceof javafx.scene.text.Text t && t.getText().contains("secreto"));
    }

    /** {@code bar} on a window of its own with a person at it, its presses told to {@code pressed} as "task/action". */
    private <B extends app.unichat.ui.TaskBar> B alone(B bar, TaskLine line, List<String> pressed) throws InterruptedException {
        PersonWindow.toolkit();
        FxWait.onFx(() -> {
            bar.use(new app.unichat.ui.TaskBar.Hands((task, action) -> pressed.add(task + "/" + action), chat -> { }));
            bar.show(line);
        });
        own = PersonStage.show(FxWait.fx(() -> new VBox(bar)), 700, 200);
        return bar;
    }

    @Test
    @Covers({"timeline/CloakBar.java:button.iconButton", "timeline/UploadBar.java:button.iconButton"})
    void theProtectionsAndTheUploadsCrossesAreToldToTheCore() throws Exception {
        List<String> pressed = new CopyOnWriteArrayList<>();
        Protection protecting = new Protection(Protection.Phase.PROTECTING, "foto.jpg", ProtectionLevel.MEDIUM, null, 0.37,
                System.currentTimeMillis() - 60_000, null);
        CloakBar cloak = alone(new CloakBar(), Present.of(TaskLines.protection(protecting, System.currentTimeMillis())), pressed);
        Node cross = FxWait.fx(() -> cloak.lookupAll(".button").iterator().next());
        Person.reachable(cross);
        Present.of(own).person.press(cross);
        assertEquals(List.of("protection/cancel"), pressed);
        Present.of(own).close();

        UploadQueue.Status done = new UploadQueue.Status(null, 1, 0, 1, 1.0, 0, UploadQueue.Phase.UPLOADING, 0, -1, null);
        UploadBar uploads = alone(new UploadBar(), Present.of(TaskLines.uploads(done, null, "file", System.currentTimeMillis())), pressed);
        Node close = FxWait.fx(() -> uploads.lookupAll(".button").stream().filter(Node::isVisible).findFirst().orElseThrow());
        assertEquals(I18n.t("uploadBar.close"), FxWait.fx(close::getAccessibleText));
        Person.reachable(close);
        Present.of(own).person.press(close);
        assertEquals(2, pressed.size(), String.valueOf(pressed));
        assertTrue(pressed.get(1).startsWith("uploads/"), String.valueOf(pressed));
    }
}

package app.unichat.ui.timeline;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.ScriptedChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Parent;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pointer over the timeline as a person moves it: onto a message and off it, and the wheel turned over the list. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TimelinePointerPressUiTest {
    private static final String CHAT = PersonWindow.FAMILY;
    private final ScriptedChatService svc = new ScriptedChatService();
    private final WindowSlot window = new WindowSlot();

    @AfterEach
    void close() throws Exception {
        window.close();
    }

    @Test
    @Covers("timeline/MessageLine.java:MessageLine.setOnMouseEntered")
    void thePointerOntoAMessageShowsItsBarAndOffItTheBarGoes() throws Exception {
        PersonWindow w = window.open(svc, CHAT);
        Message m = Rows.newest(w, CHAT, x -> x.type() == MessageType.TEXT && !x.deleted());
        Parent bar = Rows.bar(w, m); // the pointer onto its bubble, the bar waited for
        assertTrue(FxWait.fx(bar::isVisible));
        w.person.leave(Rows.bubble(w, m));
        FxWait.until("the pointer gone, the bar goes", () -> !bar.isVisible());
    }

    @Test
    @Covers("timeline/TimelineScroll.java:TimelineScroll.list.addEventFilter")
    void theWheelTurnedTowardsOlderOnesStopsFollowingTheNewest() throws Exception {
        for (int i = 0; i < 40; i++) svc.receive(CHAT, "mensaje " + i); // more than the list shows: there's somewhere to go
        PersonWindow w = window.open(svc, CHAT);
        Node list = w.find(".timeline");
        Node down = w.find(".jump-down");
        FxWait.until("opened, it follows the newest", () -> !down.isVisible() && shown(w.view.lookup(".following-badge")));
        w.person.wheel(list, -3);
        if (!FxWait.fx(down::isVisible)) w.person.wheel(list, 3); // which way a turn scrolls depends on the system
        FxWait.until("turned towards older ones, the way back down is offered", down::isVisible);
        assertFalse(FxWait.fx(() -> shown(w.view.lookup(".following-badge"))), "and it no longer says it's up to date");
    }

    private static boolean shown(@Nullable Node n) {
        return n != null && n.isVisible();
    }
}

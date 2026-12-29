package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.api.Timeline.PickFor;
import app.unichat.api.Timeline.Picking;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.model.RoomFeatures;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Picking several messages in a window's chat as the core decides it ({@link Timeline#picking}): one by one, Shift with
 * those in between, a capture's stretch; what can be picked, what still counts, what's said, and a stretch too long refused.
 */
class PickingsTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");
    private static final String WHATSAPP = "{\"id\":\"wa\",\"edit\":2,\"edit_max_age\":900,\"delete\":2,\"delete_max_age\":172800,\"reply\":2,\"reaction\":2}";

    private final MessageMenusTest.TimelineService svc = new MessageMenusTest.TimelineService();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts them
    private WindowViews views;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts it
    private Timeline timeline;

    @BeforeEach
    void start() throws Exception {
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneOffset.UTC));
        timeline = views.timeline("w");
        Chat c = ListedService.chat("!c", Network.WHATSAPP, "Ana", NOW);
        c.setFeatures(RoomFeatures.parse(new ObjectMapper().readTree(WHATSAPP)));
        svc.put(c);
        // $1 mine, $2 Ana's, $3 mine, $4 a join, $5 mine, $6 mine still going out.
        svc.say("!c", text("$1", true), text("$2", false), text("$3", true), join("$4"), text("$5", true), sending("$6"));
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
    }

    private static Message text(String id, boolean mine) {
        Message m = new Message(id, "!c", mine ? "@me" : "@ana", mine ? "Yo" : "Ana", mine, NOW.minusSeconds(600 - 60L * app.unichat.Present.of(app.unichat.support.Numbers.intOf(id.substring(1)))));
        m.setBody("texto " + id);
        return m;
    }

    private static Message join(String id) {
        Message m = text(id, false);
        m.setType(MessageType.SYSTEM);
        return m;
    }

    private static Message sending(String id) {
        Message m = text(id, true);
        m.setStatus(MessageStatus.SENDING);
        return m;
    }

    @Test
    void oneByOneAClickPicksOrUnpicksAndTheCountAndButtonAreSaid() {
        Picking p = timeline.startPicking("!c", PickFor.FORWARD, "$1");
        assertTrue(p.on());
        assertEquals(List.of("$1"), p.picked(), "started with that one");
        assertEquals(I18n.n("select.count", 1), p.count());
        assertEquals(I18n.t("select.forward"), p.go());
        assertTrue(p.goEnabled());
        assertEquals(List.of("$1", "$2"), timeline.pickMessage("!c", "$2", false).picked(), "in the chat's order");
        p = timeline.pickMessage("!c", "$1", false);
        assertEquals(List.of("$2"), p.picked(), "a click again unpicks");
        p = timeline.pickMessage("!c", "$2", false);
        assertEquals(List.of(), p.picked());
        assertFalse(p.goEnabled(), "nothing picked: nothing to forward");
        assertEquals(I18n.n("select.count", 0), p.count());
    }

    @Test
    void shiftPicksEveryOneFitForItInBetween() {
        timeline.startPicking("!c", PickFor.DELETE, "$1");
        Picking p = timeline.pickMessage("!c", "$5", true);
        assertEquals(List.of("$1", "$3", "$5"), p.picked(), "only mine, deletable for everyone: never Ana's nor a join");
        assertEquals(I18n.t("select.delete"), p.go());
        assertEquals(List.of("$1", "$3", "$5"), timeline.pickMessage("!c", "$2", false).picked(), "one not fit for it does nothing");
    }

    @Test
    void whatCanBeForwardedIsWhatItsMenuOffers() {
        timeline.startPicking("!c", PickFor.FORWARD, "$1");
        assertEquals(List.of("$1", "$2", "$3", "$5"), timeline.pickMessage("!c", "$5", true).picked(), "never a join");
        assertEquals(List.of("$1", "$2", "$3", "$5"), timeline.pickMessage("!c", "$6", true).picked(), "nor one still going out");
    }

    @Test
    void aStretchHasBothEndsAtFirstAndItsNearerEndMoves() {
        Picking p = timeline.startPicking("!c", PickFor.CAPTURE, "$2");
        assertEquals("$2", p.start());
        assertEquals("$2", p.end(), "the first is both ends");
        assertEquals(I18n.n("select.rangeCount", 1), p.count());
        assertEquals(I18n.t("select.capture"), p.go());
        p = timeline.pickMessage("!c", "$5", false);
        assertEquals(List.of("$2", "$3", "$4", "$5"), p.picked(), "everything between, a join too: nothing left out");
        Message two = svc.messages("!c").get(1);
        String from = I18n.t("select.rangeFrom", "Ana", Formats.time(two.timestamp(), ZoneOffset.UTC));
        assertEquals(new Timeline.PickEnd(true, from, I18n.t("select.rangeRemove", from)), p.ends().getFirst(), "each end said, with its ✕");
        assertEquals(2, p.ends().size());
        p = timeline.pickMessage("!c", "$3", false);
        assertEquals(List.of("$3", "$4", "$5"), p.picked(), "inside: the nearer end comes to it");
        assertEquals(List.of("$3", "$4", "$5"), timeline.pickMessage("!c", "$6", false).picked(), "one still going out can't be an end");
    }

    @Test
    void anEndTakenAwayIsPutBackByTheNextPick() {
        timeline.startPicking("!c", PickFor.CAPTURE, "$1");
        timeline.pickMessage("!c", "$5", false);
        Picking p = timeline.removePickEnd("!c", false);
        assertNull(p.end());
        assertEquals(List.of("$1"), p.picked(), "its start alone");
        assertEquals(1, p.ends().size());
        assertEquals(List.of("$1", "$2", "$3"), timeline.pickMessage("!c", "$3", false).picked(), "the end is back where picked");
    }

    @Test
    void aMessageDeletedMeanwhileNoLongerCounts() {
        timeline.startPicking("!c", PickFor.FORWARD, "$1");
        timeline.pickMessage("!c", "$2", false);
        svc.say("!c", text("$2", false), text("$3", true));
        assertEquals(List.of("$2"), timeline.picking("!c").picked(), "$1 went");
    }

    @Test
    void aStretchLongerThanACaptureDrawsIsRefused() {
        List<Message> many = new ArrayList<>();
        for (int i = 0; i <= Timeline.MAX_CAPTURE; i++) {
            Message m = new Message("$m" + i, "!c", "@ana", "Ana", false, NOW.minusSeconds(10_000L - i));
            m.setBody("uno más");
            many.add(m);
        }
        svc.say("!c", many.toArray(Message[]::new));
        timeline.startPicking("!c", PickFor.CAPTURE, "$m0");
        Picking p = timeline.pickMessage("!c", "$m" + (Timeline.MAX_CAPTURE - 1), false);
        assertEquals("", p.refusal(), Timeline.MAX_CAPTURE + " is still drawn");
        p = timeline.pickMessage("!c", "$m" + Timeline.MAX_CAPTURE, false);
        assertEquals(I18n.t("capture.tooLong", Timeline.MAX_CAPTURE), p.refusal());
        assertTrue(p.goEnabled(), "the button says why when pressed");
    }

    @Test
    void eachWindowPicksItsOwnUntilItEndsOrGoes() {
        timeline.startPicking("!c", PickFor.FORWARD, "$1");
        assertEquals(Picking.OFF, views.timeline("other").picking("!c"), "another window picks nothing");
        assertEquals(List.of("$1"), views.timeline("w").picking("!c").picked(), "the same window's, asked again");
        assertEquals(Picking.OFF, timeline.picking("!other"), "nor in another chat");
        timeline.endPicking("!c");
        assertEquals(Picking.OFF, timeline.picking("!c"));
        assertEquals(Picking.OFF, timeline.pickMessage("!c", "$1", false), "a pick after it ended starts nothing");
        timeline.startPicking("!c", PickFor.FORWARD, "$1");
        views.pickings().gone("w");
        assertEquals(Picking.OFF, timeline.picking("!c"), "a window gone takes its picking with it");
    }
}

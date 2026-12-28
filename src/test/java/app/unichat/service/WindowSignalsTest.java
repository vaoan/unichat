package app.unichat.service;

import app.unichat.api.Notice;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the core tells the windows, on its own: each window hears only what it listens to, until it goes. */
class WindowSignalsTest {
    private static final Notice N = new Notice(Notice.Kind.MESSAGE, "!c", "Ana", "hola", "");

    @Test
    void aNoticeGoesToTheWindowThatListensOrToSomeone() {
        WindowSignals s = new WindowSignals();
        List<String> heard = new ArrayList<>();
        assertFalse(s.tellNotice("a", N), "nobody listens yet");
        assertFalse(s.tellSomeone(N, null));
        s.onNotice("a", n -> heard.add("a:" + n.body()));
        s.onNotice("b", n -> heard.add("b:" + n.body()));
        assertTrue(s.tellNotice("a", N));
        assertTrue(s.tellSomeone(N, "b"), "the one asked first");
        assertTrue(s.tellSomeone(N, "gone"), "else any that listens");
        assertEquals(List.of("a:hola", "b:hola"), heard.subList(0, 2));
        assertEquals(3, heard.size());
        heard.clear();
        s.tellEveryone(N);
        assertEquals(Set.of("a:hola", "b:hola"), Set.copyOf(heard));
    }

    @Test
    void theCountAndItsTitleGoToEveryWindowAndALateOneHearsTheLast() {
        WindowSignals s = new WindowSignals();
        List<Integer> counts = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        assertEquals(-1, s.onCount("a", counts::add), "none told yet");
        s.onTitle("a", titles::add);
        s.tellCount(3);
        assertEquals(List.of(3), counts);
        assertEquals(List.of(WindowSignals.title(3)), titles);
        assertEquals(3, s.onCount("late", c -> { }), "a window that listens later starts from the last");
        assertEquals(3, s.onTitle("late", t -> { }));
    }

    @Test
    void bringAndQuitReachOnlyTheirWindow() {
        WindowSignals s = new WindowSignals();
        List<String> brought = new ArrayList<>();
        int[] quits = {0};
        s.onBring("java", brought::add);
        s.onQuit("java", () -> quits[0]++);
        assertTrue(s.tellBring("java", "!c"));
        assertFalse(s.tellBring("web", "!c"));
        assertTrue(s.tellQuit("java"));
        assertFalse(s.tellQuit("web"));
        assertEquals(List.of("!c"), brought);
        assertEquals(1, quits[0]);
    }

    @Test
    void aWindowThatGoesHearsNothingMore() {
        WindowSignals s = new WindowSignals();
        s.onNotice("a", n -> { });
        s.onQuit("b", () -> { });
        assertEquals(Set.of("a", "b"), s.listening());
        s.onQuit("b", null);
        assertEquals(Set.of("a"), s.listening(), "a listener taken away");
        s.forget("a");
        assertEquals(Set.of(), s.listening());
        assertFalse(s.tellNotice("a", N));
    }

    @Test
    void theTitleSaysTheCountOnlyWhenThereIsOne() {
        assertFalse(WindowSignals.title(0).contains("0"));
        assertTrue(WindowSignals.title(4).contains("4"));
    }
}

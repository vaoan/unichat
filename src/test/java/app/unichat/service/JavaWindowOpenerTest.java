package app.unichat.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The core opens its Java window, or brings the one there forward: {@link JavaWindowOpener}. */
class JavaWindowOpenerTest {
    @TempDir Path dir;

    private final Set<String> listening = ConcurrentHashMap.newKeySet();
    private final List<FakeProcess> started = new CopyOnWriteArrayList<>();
    private final AtomicInteger starts = new AtomicInteger();

    /** Every one made, each written to the end before the folder goes. */
    private final List<WindowStates> made = new CopyOnWriteArrayList<>();

    private WindowStates states() {
        WindowStates s = new WindowStates(dir.resolve("windows.json"));
        made.add(s);
        return s;
    }

    @AfterEach
    void written() {
        made.forEach(WindowStates::flush);
    }

    private JavaWindowOpener opener(WindowStates states) {
        return new JavaWindowOpener(states, listening::contains, () -> {
            starts.incrementAndGet();
            FakeProcess p = new FakeProcess();
            started.add(p);
            return p::isAlive;
        });
    }

    @Test
    void withNoWindowAProcessStartsAndTheChatIsItsPlace() {
        WindowStates states = states();
        opener(states).open("!chat");
        assertEquals("!chat", states.of(JavaWindowOpener.ID).place().chatId());
        assertEquals(1, starts.get());
    }

    @Test
    void withNoChatThePlaceStaysAsItWas() {
        WindowStates states = states();
        states.of(JavaWindowOpener.ID).open("!before");
        opener(states).open(null);
        assertEquals("!before", states.of(JavaWindowOpener.ID).place().chatId());
        assertEquals(1, starts.get());
    }

    @Test
    void aConnectedWindowIsBroughtForwardWithTheChat() {
        WindowStates states = states();
        List<String> brought = new CopyOnWriteArrayList<>();
        states.of(JavaWindowOpener.ID).onBring(brought::add);
        listening.add(JavaWindowOpener.ID);
        JavaWindowOpener o = opener(states);
        o.open("!chat");
        o.open(null);
        assertEquals(List.of("!chat", ""), brought);
        assertEquals(0, starts.get());
    }

    /** A notice about one message ({@code <chat>#<message>}): the chat is the place, the whole target goes to the window. */
    @Test
    void aNoticesTargetKeepsItsChatAsThePlace() {
        WindowStates states = states();
        List<String> brought = new CopyOnWriteArrayList<>();
        states.of(JavaWindowOpener.ID).onBring(brought::add);
        listening.add(JavaWindowOpener.ID);
        opener(states).open("!chat#$event");
        assertEquals("!chat", states.of(JavaWindowOpener.ID).place().chatId());
        assertEquals(List.of("!chat#$event"), brought);
    }

    @Test
    void twoOpensInARowStartOneWindow() {
        WindowStates states = states();
        JavaWindowOpener o = opener(states);
        o.open(null);
        o.open("!chat");
        assertEquals(1, starts.get(), "the first is on its way: it opens where the second asked");
        assertEquals("!chat", states.of(JavaWindowOpener.ID).place().chatId());
    }

    @Test
    void aWindowWhoseEventsEndedIsStartedAgain() {
        WindowStates states = states();
        states.of(JavaWindowOpener.ID).onBring(id -> { });
        listening.add(JavaWindowOpener.ID);
        JavaWindowOpener o = opener(states);
        o.open(null);
        assertEquals(0, starts.get());
        listening.remove(JavaWindowOpener.ID); // killed: its events ended
        states.gone(JavaWindowOpener.ID);
        o.open(null);
        assertEquals(1, starts.get());
        started.getFirst().alive = false; // and that one died too
        o.open(null);
        assertEquals(2, starts.get());
    }

    @Test
    void aWindowThatCouldNotStartIsTriedAgainNextTime() {
        WindowStates states = states();
        AtomicInteger tries = new AtomicInteger();
        JavaWindowOpener o = new JavaWindowOpener(states, listening::contains, () -> {
            tries.incrementAndGet();
            return null;
        });
        o.open(null);
        o.open(null);
        assertEquals(2, tries.get());
        assertNull(states.of(JavaWindowOpener.ID).place().chatId());
    }

    /** A window's program, alive until the test says. */
    static final class FakeProcess {
        volatile boolean alive = true;

        boolean isAlive() { return alive; }
    }
}

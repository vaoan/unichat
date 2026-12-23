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
    /** Whether a Java window's program holds its folder: one there or on its way, whoever started it. */
    private final java.util.concurrent.atomic.AtomicBoolean windowRuns = new java.util.concurrent.atomic.AtomicBoolean();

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
        return new JavaWindowOpener(states, listening::contains, windowRuns::get, () -> {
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
        windowRuns.set(true);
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
        windowRuns.set(true);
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
        windowRuns.set(true);
        JavaWindowOpener o = opener(states);
        o.open(null);
        assertEquals(0, starts.get());
        listening.remove(JavaWindowOpener.ID); // killed: its events ended
        states.gone(JavaWindowOpener.ID);
        windowRuns.set(false);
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
        JavaWindowOpener o = new JavaWindowOpener(states, listening::contains, windowRuns::get, () -> {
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

    /** "Salir" from the tray with the Java window there: the window is asked first, and the end waits for it (or the fallback). */
    @Test
    void theTraysQuitAsksTheWindowFirst() {
        WindowStates states = states();
        List<String> did = new CopyOnWriteArrayList<>();
        states.of(JavaWindowOpener.ID).onQuit(() -> did.add("window asked"));
        listening.add(JavaWindowOpener.ID);
        windowRuns.set(true);
        List<Runnable> later = new CopyOnWriteArrayList<>();
        opener(states).quit(() -> did.add("core ended"), later::add);
        assertEquals(List.of("window asked"), did, "the core waits for the window to finish its work");
        assertEquals(1, later.size(), "and ends by itself if the window never asks");
        later.getFirst().run();
        assertEquals(List.of("window asked", "core ended"), did);
    }

    /** "Salir" from the tray with no window: the core ends at once. */
    @Test
    void theTraysQuitWithNoWindowEndsAtOnce() {
        WindowStates states = states();
        List<String> did = new CopyOnWriteArrayList<>();
        states.of(JavaWindowOpener.ID).onQuit(() -> did.add("window asked")); // left by a window whose events ended
        List<Runnable> later = new CopyOnWriteArrayList<>();
        opener(states).quit(() -> did.add("core ended"), later::add);
        assertEquals(List.of("core ended"), did);
        assertEquals(List.of(), later);
    }

    /**
     * A window killed: its program let its folder go at once, while its events still look open until the next write
     * (15 to 30 s). The next open starts a new one instead of bringing one that's gone.
     */
    @Test
    void aWindowKilledIsReplacedOnTheNextOpenAtOnce() {
        WindowStates states = states();
        states.of(JavaWindowOpener.ID).onBring(id -> { }); // still heard: its events not yet seen to end
        listening.add(JavaWindowOpener.ID);
        windowRuns.set(false); // its program is gone
        opener(states).open(null);
        assertEquals(1, starts.get());
    }

    /** The first window, which the plain start started and not the core, is on its way: a tray click starts no second one. */
    @Test
    void aWindowOnItsWayThatTheCoreDidNotStartIsLeftToCome() {
        WindowStates states = states();
        windowRuns.set(true); // its folder held, its events not yet open
        opener(states).open("!chat");
        assertEquals(0, starts.get());
        assertEquals("!chat", states.of(JavaWindowOpener.ID).place().chatId(), "it opens where asked");
    }
}

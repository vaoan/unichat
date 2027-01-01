package app.unichat.support;

import app.unichat.Collected;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A listener that never keeps what it tells: it tells it while it lives, and leaves once it's gone. */
class WeakListenerTest {
    /** What a listener tells, counting each time. */
    private static final class Part {
        final AtomicInteger told = new AtomicInteger();

        void heard() { told.incrementAndGet(); }
    }

    @Test
    void itTellsWhatLives() {
        Part part = new Part();
        List<Runnable> listeners = new CopyOnWriteArrayList<>();
        Runnable l = WeakListener.of(part, Part::heard, listeners::remove);
        listeners.add(l);
        listeners.forEach(Runnable::run);
        listeners.forEach(Runnable::run);
        assertEquals(2, part.told.get());
        assertEquals(List.of(l), listeners, "still listening while what it tells lives");
    }

    @Test
    void whatItTellsIsNeverKeptAndOnceGoneItLeaves() {
        List<Runnable> listeners = new CopyOnWriteArrayList<>();
        WeakReference<Part> part = listened(listeners);
        assertTrue(Collected.collected(part), "the listener kept what it tells");
        listeners.forEach(Runnable::run);
        assertTrue(listeners.isEmpty(), "the first call after it went takes the listener away");
    }

    @Test
    void oneAndTwoThingsAreToldAndNeverKeepTheirPart() {
        List<String> heard = new CopyOnWriteArrayList<>();
        List<java.util.function.Consumer<String>> ones = new CopyOnWriteArrayList<>();
        List<java.util.function.BiConsumer<String, Integer>> twos = new CopyOnWriteArrayList<>();
        WeakReference<Part> part = told(heard, ones, twos);
        assertEquals(List.of("one a", "two b 2"), heard, "told while the part lives");
        assertTrue(Collected.collected(part), "a listener kept what it tells");
        ones.forEach(l -> l.accept("c"));
        twos.forEach(l -> l.accept("d", 4));
        assertEquals(List.of("one a", "two b 2"), heard, "nothing told once it's gone");
        assertTrue(ones.isEmpty() && twos.isEmpty(), "each left where it listened");
    }

    @Test
    void aHeldPartIsToldWhileItLivesAndLeavesOnceGone() {
        List<String> heard = new CopyOnWriteArrayList<>();
        WeakListener.Held<Part> held = held();
        assertTrue(Collected.collected(new WeakReference<>(new Object())), "a collection ran");
        Part part = new Part();
        WeakListener.Held<Part> alive = new WeakListener.Held<>(part);
        alive.tell(p -> heard.add("told"), () -> heard.add("left"));
        assertEquals(List.of("told"), heard, "told while it lives");
        assertEquals(0, part.told.get(), "only what heard does");
        WeakReference<Part> probe = new WeakReference<>(new Part());
        assertTrue(Collected.collected(probe));
        held.tell(p -> heard.add("told again"), () -> heard.add("left"));
        assertEquals(List.of("told", "left"), heard, "once gone, the listener leaves");
    }

    private static WeakListener.Held<Part> held() {
        return new WeakListener.Held<>(new Part());
    }

    private static WeakReference<Part> told(List<String> heard, List<java.util.function.Consumer<String>> ones,
                                            List<java.util.function.BiConsumer<String, Integer>> twos) {
        Part part = new Part();
        ones.add(WeakListener.one(part, (p, a) -> heard.add("one " + a), ones::remove));
        twos.add(WeakListener.two(part, (p, a, b) -> heard.add("two " + a + " " + b), twos::remove));
        ones.forEach(l -> l.accept("a"));
        twos.forEach(l -> l.accept("b", 2));
        return new WeakReference<>(part);
    }

    private static WeakReference<Part> listened(List<Runnable> listeners) {
        Part part = new Part();
        listeners.add(WeakListener.of(part, Part::heard, listeners::remove));
        return new WeakReference<>(part);
    }
}

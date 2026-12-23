package app.unichat;

import app.unichat.api.WindowState;
import app.unichat.service.WindowStates;
import app.unichat.support.Seen;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Whether anyone can see Unichat, in the core alone: some window there and shown, and the screen here. It was always
 * true, so the cloud never paused its media while nobody could see Unichat.
 */
class CoreSeenTest {
    /** What the screen-away source was handed: the test says the screen locked through it. */
    private final List<Consumer<Boolean>> away = new CopyOnWriteArrayList<>();

    @AfterEach
    void seenAgain() {
        Seen.reset(true); // every other test starts seen
    }

    @Test
    void withNoWindowNobodySeesUnichat() {
        CoreMain.followSeen(WindowStates.inMemory(), away::add);
        assertFalse(Seen.get().now());
    }

    @Test
    void aWindowThereAndShownIsSeenUntilItSaysItIsHiddenOrGoes() {
        WindowStates states = WindowStates.inMemory();
        CoreMain.followSeen(states, away::add);
        WindowState w = states.of("java");
        w.onTitle(t -> { }); // a window connects: it hears the core
        assertTrue(Seen.get().now(), "a window connected is shown");
        w.shown(false);
        assertFalse(Seen.get().now(), "minimised");
        w.shown(true);
        assertTrue(Seen.get().now());
        states.gone("java");
        assertFalse(Seen.get().now(), "its events ended");
    }

    @Test
    void theScreenAwayIsNobodySeeing() {
        WindowStates states = WindowStates.inMemory();
        CoreMain.followSeen(states, away::add);
        states.of("web").onCount(c -> { });
        assertTrue(Seen.get().now());
        assertEquals(1, away.size(), "the screen's source started");
        away.getFirst().accept(true);
        assertFalse(Seen.get().now(), "the screen locked");
        away.getFirst().accept(false);
        assertTrue(Seen.get().now());
    }
}

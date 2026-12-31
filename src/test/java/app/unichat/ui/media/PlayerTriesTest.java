package app.unichat.ui.media;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The rule for a clip's players, with fake players: no JavaFX media. */
class PlayerTriesTest {
    private final List<String> made = new ArrayList<>();
    private final List<String> letGo = new ArrayList<>();
    private final List<List<String>> gaveUp = new ArrayList<>();
    /** How each made player says it failed later, by name. */
    private final List<Consumer<String>> failures = new ArrayList<>();
    private boolean live = true;
    private int opened;

    private final PlayerTries<String> tries = new PlayerTries<>("test", null, "fallback");

    /** Players named p1, p2…, each failing at once with {@code atOnce}'s word for it (null: made, failing later if told). */
    private void open(@Nullable String... atOnce) {
        tries.open(() -> live, failed -> {
            String why = opened < atOnce.length ? atOnce[opened] : null;
            opened++;
            if (why != null) {
                failed.accept(why);
                return null;
            }
            return "p" + opened;
        }, (p, failed) -> {
            made.add(p);
            failures.add(failed);
        }, letGo::add, gaveUp::add);
    }

    @Test
    void aPlayerThatFailsIsLetGoAndTheNextOnePlays() {
        open();
        assertEquals(List.of("p1"), made);
        failures.getFirst().accept("UNKNOWN");
        assertEquals(List.of("p1"), letGo, "the failed one let go");
        assertEquals(List.of("p1", "p2"), made, "and another made");
        assertEquals(List.of(), gaveUp);
    }

    @Test
    void oneThatFailsAtOnceIsFollowedByAnother() {
        open("UNKNOWN");
        assertEquals(List.of("p2"), made);
        assertEquals(List.of(), letGo, "nothing was made to let go");
        assertEquals(List.of(), gaveUp);
    }

    @Test
    void whenEveryTryFailsItGivesUpOnceWithEveryReasonAndEachMadeOneLetGo() {
        open();
        failures.getFirst().accept("UNKNOWN");
        failures.get(1).accept("ended early");
        assertEquals(List.of("p1", "p2"), made, "only as many as the rule allows: " + PlayerTries.TRIES);
        assertEquals(List.of("p1", "p2"), letGo, "a let-go per failed one");
        assertEquals(List.of(List.of("UNKNOWN", "ended early")), gaveUp);
    }

    @Test
    void failingAtOnceEveryTimeGivesUpOnce() {
        open("UNKNOWN", "never ready");
        assertEquals(List.of(), made);
        assertEquals(List.of(List.of("UNKNOWN", "never ready")), gaveUp);
    }

    @Test
    void aFailureSaidTwiceOrByAnOlderPlayerIsOldNews() {
        open();
        Consumer<String> first = failures.getFirst();
        first.accept("UNKNOWN");
        first.accept("UNKNOWN");
        first.accept("ended early");
        assertEquals(List.of("p1", "p2"), made, "the first one's failure made one more, once");
        assertEquals(List.of("p1"), letGo);
        assertEquals(List.of(), gaveUp, "the one playing now hasn't failed");
    }

    @Test
    void nothingIsMadeOrHeardOnceItsNoLongerWanted() {
        open();
        live = false;
        failures.getFirst().accept("UNKNOWN");
        assertEquals(List.of(), letGo, "its user let it go itself (closed, scrolled away)");
        assertEquals(List.of("p1"), made);
        assertEquals(List.of(), gaveUp);
        tries.open(() -> live, failed -> "never", (p, failed) -> made.add(p), letGo::add, gaveUp::add);
        assertEquals(List.of("p1"), made, "closed: nothing opened");
    }
}

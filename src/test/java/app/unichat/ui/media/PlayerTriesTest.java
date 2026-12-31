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
    /** Each let-go's end, by player: done at once unless {@link #slowLetGo} (as JavaFX's, disposed on another thread). */
    private final java.util.Map<String, Runnable> gone = new java.util.HashMap<>();
    private boolean slowLetGo;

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
        }, this::letGo, gaveUp::add);
    }

    private void letGo(String p, Runnable end) {
        letGo.add(p);
        if (slowLetGo) gone.put(p, end);
        else end.run();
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
        failures.get(2).accept("ERROR_MEDIA_INVALID");
        assertEquals(List.of("p1", "p2", "p3"), made, "only as many as the rule allows: " + PlayerTries.TRIES);
        assertEquals(List.of("p1", "p2", "p3"), letGo, "a let-go per failed one");
        assertEquals(List.of(List.of("UNKNOWN", "ended early", "ERROR_MEDIA_INVALID")), gaveUp);
    }

    /** Windows' player failed about half the time, now and then twice running: three tries, so a third may still play. */
    @Test
    void aThirdPlayerIsMadeAfterTwoFail() {
        open();
        failures.getFirst().accept("UNKNOWN");
        failures.get(1).accept("ended early");
        assertEquals(List.of("p1", "p2", "p3"), made);
        assertEquals(List.of(), gaveUp, "the third may still play");
    }

    @Test
    void failingAtOnceEveryTimeGivesUpOnce() {
        open("UNKNOWN", "never ready", "refused");
        assertEquals(List.of(), made);
        assertEquals(List.of(List.of("UNKNOWN", "never ready", "refused")), gaveUp);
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
        tries.open(() -> live, failed -> "never", (p, failed) -> made.add(p), this::letGo, gaveUp::add);
        assertEquals(List.of("p1"), made, "closed: nothing opened");
    }

    /**
     * On Windows the player made right after one failed failed too (ERROR_MEDIA_INVALID, or ended at once): the one
     * before was still being disposed. The next is made only once the failed one is gone.
     */
    @Test
    void theNextPlayerIsMadeOnlyOnceTheFailedOneIsGone() {
        slowLetGo = true;
        open();
        failures.getFirst().accept("UNKNOWN");
        assertEquals(List.of("p1"), letGo);
        assertEquals(List.of("p1"), made, "nothing more while p1 is still being let go");
        app.unichat.Present.of(gone.get("p1")).run();
        assertEquals(List.of("p1", "p2"), made, "p2 once p1 is gone");
    }

    @Test
    void theFallbackComesOnlyOnceTheLastFailedOneIsGone() {
        slowLetGo = true;
        open();
        failures.getFirst().accept("UNKNOWN");
        app.unichat.Present.of(gone.get("p1")).run();
        failures.get(1).accept("ended early");
        app.unichat.Present.of(gone.get("p2")).run();
        failures.get(2).accept("ended early");
        assertEquals(List.of(), gaveUp, "p3 still being let go");
        app.unichat.Present.of(gone.get("p3")).run();
        assertEquals(List.of(List.of("UNKNOWN", "ended early", "ended early")), gaveUp);
    }

    @Test
    void closedWhileTheFailedOneIsLetGoNothingMoreHappens() {
        slowLetGo = true;
        open();
        failures.getFirst().accept("UNKNOWN");
        live = false;
        app.unichat.Present.of(gone.get("p1")).run();
        assertEquals(List.of("p1"), made);
        assertEquals(List.of(), gaveUp);
    }
}

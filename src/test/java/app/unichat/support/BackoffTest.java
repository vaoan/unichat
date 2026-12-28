package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The one retry formula: the first wait, doubling, never past the most. */
class BackoffTest {
    private static List<Long> seconds(Duration first, Duration max, int... failures) {
        return IntStream.of(failures).mapToObj(f -> Backoff.delay(first, max, f).toSeconds()).toList();
    }

    @Test
    void doublesFromTheFirstUpToTheMost() {
        assertEquals(List.of(1L, 2L, 4L, 8L, 16L, 30L, 30L), seconds(Duration.ofSeconds(1), Duration.ofSeconds(30), 1, 2, 3, 4, 5, 6, 7));
        assertEquals(List.of(60L, 120L, 3600L), seconds(Duration.ofMinutes(1), Duration.ofHours(1), 1, 2, 9));
    }

    @Test
    void manyFailuresNeverOverflowAndNoneIsTheFirst() {
        assertEquals(List.of(300L, 300L), seconds(Duration.ofSeconds(30), Duration.ofMinutes(5), 1_000_000, Integer.MAX_VALUE));
        assertEquals(List.of(30L, 30L), seconds(Duration.ofSeconds(30), Duration.ofMinutes(5), 0, -3));
    }
}

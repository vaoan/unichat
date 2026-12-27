package app.unichat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class InOrderTest {

    @Test
    void whatIsAddedWhileTellingIsToldAfterByTheSameOne() {
        InOrder<String> line = new InOrder<>();
        List<String> told = new ArrayList<>();
        assertTrue(line.add("w", "first"), "nobody tells w: the first to add does");
        line.tell(List.of("w"), (k, v) -> {
            told.add(v);
            if ("first".equals(v)) assertFalse(line.add("w", "second"), "w is being told: the second waits in the line");
        });
        assertEquals(List.of("first", "second"), told);
        assertTrue(line.add("w", "third"), "the line emptied: the next to add tells it");
    }

    @Test
    void aListenerThatThrowsDoesntLeaveTheKeyStuck() {
        InOrder<String> line = new InOrder<>();
        List<String> told = new ArrayList<>();
        assertTrue(line.add("w", "boom"));
        assertThrows(IllegalStateException.class, () -> line.tell(List.of("w"), (k, v) -> {
            if ("boom".equals(v)) {
                line.add("w", "after");
                throw new IllegalStateException("a listener failed");
            }
            told.add(v);
        }));
        assertEquals(List.of("after"), told, "the rest of the line is still told");
        assertTrue(line.add("w", "next"), "and the key is free for the next");
    }

    @Test
    void eachKeyHasItsOwnLine() {
        InOrder<String> line = new InOrder<>();
        assertTrue(line.add("a", "1"));
        assertTrue(line.add("b", "1"), "another window is told by its own mover");
    }

    /** An Error (a test's assertion, a stack overflow) left the key held: nothing after it was ever told. */
    @Test
    void anErrorDoesntLeaveTheKeyStuckEither() {
        InOrder<String> line = new InOrder<>();
        assertTrue(line.add("w", "boom"));
        assertThrows(AssertionError.class, () -> line.tell(List.of("w"), (k, v) -> { throw new AssertionError("a listener's check"); }));
        assertTrue(line.add("w", "next"), "the key is free for the next");
    }

    /** One key's listener failing stopped the other keys' lines, held for good by a thread that had gone. */
    @Test
    void oneKeyFailingStillTellsTheOthers() {
        InOrder<String> line = new InOrder<>();
        List<String> told = new ArrayList<>();
        assertTrue(line.add("a", "1"));
        assertTrue(line.add("b", "1"));
        assertThrows(IllegalStateException.class, () -> line.tell(List.of("a", "b"), (k, v) -> {
            if ("a".equals(k)) throw new IllegalStateException("a's listener failed");
            told.add(k);
        }));
        assertEquals(List.of("b"), told);
        assertTrue(line.add("b", "2"), "and b is free for the next");
    }

    /** An Error after an exception went as the exception's suppressed one: a caller catching exceptions swallowed it. */
    @Test
    void anErrorIsThrownBeforeAnyException() {
        InOrder<String> line = new InOrder<>();
        assertTrue(line.add("a", "1"));
        assertTrue(line.add("b", "1"));
        AssertionError e = assertThrows(AssertionError.class, () -> line.tell(List.of("a", "b"), (k, v) -> {
            if ("a".equals(k)) throw new IllegalStateException("first");
            throw new AssertionError("then this");
        }));
        assertEquals(1, e.getSuppressed().length, "with the exception it came after");
    }
}

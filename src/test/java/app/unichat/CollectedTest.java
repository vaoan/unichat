package app.unichat;

import org.junit.jupiter.api.Test;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code UploadQueueTest} asked {@code assertFalse(collected(held))} of an object it held: every one of the 50 rounds
 * ran, and on a loaded heap the test took a minute and hit JUnit's limit. "Still held" is one collection.
 */
class CollectedTest {
    private static long collections() {
        long n = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) n += Math.max(0, gc.getCollectionCount());
        return n;
    }

    @Test
    void whatIsStillHeldIsSeenAfterOneCollection() {
        Object kept = new Object();
        WeakReference<Object> ref = new WeakReference<>(kept);
        long before = collections();
        assertTrue(Collected.held(ref), "something holds it");
        long ran = collections() - before;
        assertTrue(ran >= 1, "a collection ran");
        assertTrue(ran < 10, "not round after round: " + ran + " collections");
        assertTrue(ref.refersTo(kept), "and it's the one held to here");
    }

    @Test
    void whatNothingHoldsIsNotHeld() {
        assertFalse(Collected.held(new WeakReference<>(new Object())), "one collection clears what only a weak reference holds");
    }
}

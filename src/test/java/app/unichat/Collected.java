package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.lang.ref.Reference;

/** What a test sees of the garbage collector: whether anything but weak references still holds an object. */
public final class Collected {
    private static final int ROUNDS = 50;

    private Collected() { }

    /** One collection, then whether {@code ref}'s object is gone (for a wait that runs it again until it is). */
    @SuppressFBWarnings(value = "DM_GC", justification = "it measures what is kept after a collection (as its NOPMD says)")
    public static boolean gone(Reference<?> ref) {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, it measures what is kept after a collection
        return ref.get() == null;
    }

    /**
     * Whether something still holds {@code ref}'s object, after one collection: a full collection clears every weak
     * reference whose object nothing else holds in the same pause, so a second says nothing more. For "still held";
     * {@link #collected} is for "gone", which may take rounds while what held it lets go, and runs every round when it
     * isn't (50 full collections, a minute on a loaded heap).
     */
    public static boolean held(Reference<?> ref) {
        return !gone(ref);
    }

    /** Whether {@code ref}'s object is gone within a bounded number of collections: false, something still holds it. */
    public static boolean collected(Reference<?> ref) {
        for (int round = 0; round < ROUNDS; round++) {
            if (gone(ref)) return true;
        }
        return false;
    }
}

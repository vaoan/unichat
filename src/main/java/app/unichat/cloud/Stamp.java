package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * One entry of a part merged per entry ({@link EntriesPart}): its value and when a computer set it, or when one removed
 * it ({@code value} null). Two stamps of one key meet as {@link #later}, a choice that's the same whichever arrives first,
 * so every computer ends with the same entries in any order. Pure.
 */
record Stamp(@Nullable JsonNode value, Instant at) {
    /** Removed at {@code at}. */
    static Stamp removed(Instant at) {
        return new Stamp(null, at);
    }

    boolean gone() {
        return value == null;
    }

    /**
     * The one that stands: the later; at the same moment a removal (a removal sticks), then the greater value as written.
     * Commutative, associative and idempotent: a merge of any computers' entries, in any order, gives the same.
     */
    static Stamp later(@Nullable Stamp a, Stamp b) {
        if (a == null) return b;
        int byTime = a.at.compareTo(b.at);
        if (byTime != 0) return byTime > 0 ? a : b;
        if (a.gone() || b.gone()) return a.gone() ? a : b;
        return Stamps.text(a.value).compareTo(Stamps.text(b.value)) >= 0 ? a : b;
    }
}

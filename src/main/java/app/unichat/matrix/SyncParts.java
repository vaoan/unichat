package app.unichat.matrix;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A /sync answer as {@link SyncProcessor} takes it in: the account's data, then one section's rooms at a time. A small
 * answer is a tree ({@link #of}); a whole one streams from disk a room at a time ({@link SyncFile}), as a tree of a
 * whole account's sync filled the core's heap.
 */
interface SyncParts extends AutoCloseable {
    /** The token the next sync starts from; null when there is none. */
    @Nullable String nextBatch();

    /** The account's own data events ({@code account_data.events}). */
    Iterable<JsonNode> accountData();

    /** Each room of {@code section} ({@code join}, {@code invite}, {@code leave}), in the answer's order. */
    void rooms(String section, BiConsumer<String, JsonNode> each);

    /** What it holds is let go (a download on disk is deleted). */
    @Override
    default void close() { /* a tree holds nothing to let go */ }

    static SyncParts of(JsonNode sync) {
        return new SyncParts() {
            @Override public @Nullable String nextBatch() { return sync.path("next_batch").asText(null); }

            @Override public Iterable<JsonNode> accountData() { return sync.path("account_data").path("events"); }

            @Override public void rooms(String section, BiConsumer<String, JsonNode> each) {
                for (Map.Entry<String, JsonNode> e : sync.path("rooms").path(section).properties()) each.accept(e.getKey(), e.getValue());
            }
        };
    }
}

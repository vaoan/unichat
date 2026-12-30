package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One kind of thing a part merged per entry carries ({@link EntriesPart}), as its owner hands it: what this computer
 * holds now (its own keys and JSON values), whether a key missing from that was removed here, and how the merged values
 * are taken in. Its keys reach the account under {@code tag} ({@link Stamps#key}), so two families never meet.
 *
 * @param tag    the family's name in the account's file
 * @param here   this computer's entries now; null while it can't say yet (not loaded: nothing of it is noted nor taken in)
 * @param knows  whether a key missing from {@code here} was removed here; false where this computer can't tell (a chat
 *               that isn't on it), so it's never a removal
 * @param adopt  takes these in (a null value removes its key); whether anything changed here
 */
public record EntryFamily(String tag, Supplier<@Nullable Map<String, JsonNode>> here, Predicate<String> knows,
                          Predicate<Map<String, @Nullable JsonNode>> adopt) {
    /** One whose every key is known here: what's missing was removed. */
    public static EntryFamily whole(String tag, Supplier<Map<String, JsonNode>> here, Predicate<Map<String, @Nullable JsonNode>> adopt) {
        return new EntryFamily(tag, () -> here.get(), k -> true, adopt); // NOPMD: LambdaCanBeMethodReference, NullAway sees a nullable supplier only so
    }

    /** This family's entries under their keys in the part, or null while it can't say. */
    @Nullable Map<String, JsonNode> tagged() {
        Map<String, JsonNode> mine = here.get();
        if (mine == null) return null;
        Map<String, JsonNode> out = new TreeMap<>();
        mine.forEach((k, v) -> out.put(Stamps.key(tag, k), v));
        return out;
    }

    /** The owner's own key of a part's {@code key}, or null when it isn't this family's. */
    @Nullable String own(String key) {
        var parts = Stamps.parts(key);
        return parts.size() == 2 && parts.get(0).equals(tag) ? parts.get(1) : null;
    }
}

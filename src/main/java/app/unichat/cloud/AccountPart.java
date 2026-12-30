package app.unichat.cloud;

import java.io.IOException;
import java.time.Instant;

/** One file of the account kept the same on every computer: a whole one ({@link SyncedPart}) or merged per entry ({@link EntriesPart}). */
interface AccountPart {
    /** One round with the account; what it did. */
    SyncedPart.Action sync(Storage dav, Instant now) throws IOException;

    /**
     * One round over only the entries {@code scope} takes (by key, {@link EntriesPart}): the rest stay as they are, here
     * and in the account. A part that's one whole file has no entries to choose: all of it.
     */
    default SyncedPart.Action sync(Storage dav, Instant now, java.util.function.Predicate<String> scope) throws IOException {
        return sync(dav, now);
    }

    /** Whether {@code plain} at {@code path} is this part as this computer last agreed on it. */
    boolean holds(String path, byte[] plain);

    /** The account's file is another one now (the vault opened or closed here): read it again next round. */
    void unseen();
}

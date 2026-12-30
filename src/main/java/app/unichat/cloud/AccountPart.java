package app.unichat.cloud;

import java.io.IOException;
import java.time.Instant;

/** One file of the account kept the same on every computer: a whole one ({@link SyncedPart}) or merged per entry ({@link EntriesPart}). */
interface AccountPart {
    /** One round with the account; what it did. */
    SyncedPart.Action sync(Storage dav, Instant now) throws IOException;

    /** Whether {@code plain} at {@code path} is this part as this computer last agreed on it. */
    boolean holds(String path, byte[] plain);

    /** The account's file is another one now (the vault opened or closed here): read it again next round. */
    void unseen();
}

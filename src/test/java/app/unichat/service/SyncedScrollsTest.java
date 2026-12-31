package app.unichat.service;

import app.unichat.model.ConnectionState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where each chat was left being read, by key: every chat's held, however many, so none comes back each round. */
class SyncedScrollsTest {
    @Test
    void everyChatsPlaceIsHeldHoweverManyChatsThereAre() {
        WindowStates states = WindowStates.inMemory();
        SyncedScrolls scrolls = new SyncedScrolls(new MockChatService() {
            @Override public ConnectionState connectionState() { return ConnectionState.ONLINE; }
        }, states);
        for (int i = 0; i <= 2 * WindowStates.SCROLLS_KEPT; i++) states.placeByKey("telegram:" + i, SyncedScrolls.NEWEST.toString());
        assertTrue(scrolls.knows("telegram:0"), "let go, the account's would be taken again each round, moving its chat again");
        assertTrue(scrolls.knows("telegram:" + 2 * WindowStates.SCROLLS_KEPT));
    }
}

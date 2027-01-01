package app.unichat.service;

import app.unichat.model.ConnectionState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where each chat was left being read, by key: every chat's held, however many, so none comes back each round. */
class SyncedScrollsTest {
    private final WindowStates states = WindowStates.inMemory();
    private final MockChatService svc = new MockChatService() {
        @Override public ConnectionState connectionState() { return ConnectionState.ONLINE; }
    };

    @Test
    void aChatLeftTakesItsPlaceWithIt() {
        SyncedScrolls scrolls = new SyncedScrolls(svc, states);
        String key = svc.chats().stream().map(app.unichat.model.Chat::prefKey).filter(k -> k != null).findFirst().orElseThrow();
        states.placeByKey(key, SyncedScrolls.NEWEST.toString());
        states.placeByKey("telegram:left-long-ago", SyncedScrolls.NEWEST.toString());
        assertEquals(java.util.Set.of(key), app.unichat.Present.of(scrolls.here()).keySet());
        assertFalse(scrolls.knows("telegram:left-long-ago"), "the account's stays, for the computers that have it");
    }

    @Test
    void onlyAPlaceThatCanBeReadIsHeld() {
        SyncedScrolls scrolls = new SyncedScrolls(svc, states);
        states.placeByKey("telegram:1", "{not json");
        assertFalse(scrolls.knows("telegram:1"), "left out of here(): not a removal either");
    }

    @Test
    void everyChatsPlaceIsHeldHoweverManyChatsThereAre() {
        SyncedScrolls scrolls = new SyncedScrolls(svc, states);
        for (int i = 0; i <= 2 * WindowStates.SCROLLS_KEPT; i++) states.placeByKey("telegram:" + i, SyncedScrolls.NEWEST.toString());
        assertTrue(scrolls.knows("telegram:0"), "let go, the account's would be taken again each round, moving its chat again");
        assertTrue(scrolls.knows("telegram:" + 2 * WindowStates.SCROLLS_KEPT));
    }

    /** The places are every session's: what reads them for a session's cloud never keeps its service once the cloud went. */
    @Test
    void theSharedPlacesKeepNoServiceOfACloudGone() {
        java.lang.ref.WeakReference<MockChatService> gone = scrollsOfItsOwn();
        assertTrue(states.scrollHeard(), "its scrolls listen to the places");
        assertTrue(app.unichat.Collected.collected(gone), "the places' scroll listener held the service");
        assertTrue(states.placeCame("telegram:1", null, "{\"at\":1}", "!one", "$m3"));
        states.of("java").scrolledTo("!one", "$m4"); // told to a listener whose scrolls are gone
        assertFalse(states.scrollHeard(), "it left the places");
    }

    private java.lang.ref.WeakReference<MockChatService> scrollsOfItsOwn() {
        MockChatService other = new MockChatService();
        var _ = new SyncedScrolls(other, states);
        return new java.lang.ref.WeakReference<>(other);
    }
}

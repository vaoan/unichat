package app.unichat.support;

import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.assertThrows;

/** With no vault, nothing goes anywhere: every call says so, none pretends it went. */
class HandoffBoxTest {
    @Test
    void withoutAVaultEveryCallFails() {
        HandoffBox none = HandoffBox.NONE;
        for (org.junit.jupiter.api.function.Executable call : java.util.List.<org.junit.jupiter.api.function.Executable>of(
                () -> none.post(new HandoffRequest("id", "m", "name", "telegram", "other", "https://t.me/x", java.time.Instant.EPOCH)), none::withdraw,
                none::addressedHere, none::anyAsked)) {
            assertThrows(HandoffBox.Closed.class, call); // not open here: nothing now, never a failure to log
        }
    }
}

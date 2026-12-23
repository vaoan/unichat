package app.unichat.service;

import app.unichat.model.Chat;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Typing…" is the server's to say, and so is its end: a server that never says the end (a bridge's typing with no
 * timeout, a timeout the server drops without telling) left a contact typing for a day. What isn't heard again goes.
 */
class TypingTimeoutTest {
    private static final Instant T0 = Instant.parse("2026-12-22T10:00:00Z");
    private final TypingTimeout timeout = new TypingTimeout();

    private Chat typing(String who) {
        Chat c = new Chat("!" + who);
        c.setTyping(Set.of(who));
        timeout.heard(List.of(c.id()), T0);
        return c;
    }

    @Test
    void typingNotHeardAgainGoesAfterItsTime() {
        Chat c = typing("Neko");
        assertFalse(timeout.expire(List.of(c), T0.plus(TypingTimeout.LASTS).minusSeconds(1)), "still in its time");
        assertEquals(Set.of("Neko"), c.typing());
        assertTrue(timeout.expire(List.of(c), T0.plus(TypingTimeout.LASTS)), "said: the list draws again");
        assertEquals(Set.of(), c.typing());
    }

    @Test
    void typingHeardAgainStays() {
        Chat c = typing("Neko");
        timeout.heard(List.of(c.id()), T0.plusSeconds(20));
        assertFalse(timeout.expire(List.of(c), T0.plus(TypingTimeout.LASTS)));
        assertEquals(Set.of("Neko"), c.typing());
    }

    @Test
    void typingWhoseHearingWasntToldGetsItsTimeFromTheFirstLook() {
        Chat c = new Chat("!neko");
        c.setTyping(Set.of("Neko"));
        assertFalse(timeout.expire(List.of(c), T0));
        assertTrue(timeout.expire(List.of(c), T0.plus(TypingTimeout.LASTS)));
    }

    @Test
    void nobodyTypingIsNothingToSay() {
        assertFalse(timeout.expire(List.of(new Chat("!quiet")), T0.plus(java.time.Duration.ofDays(1))));
    }
}

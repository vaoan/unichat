package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RandomsTest {
    @Test
    void hexIsTwoCharactersPerByteAndNeverTheSame() {
        String a = Randoms.hex(16);
        assertEquals(32, a.length());
        assertTrue(a.matches("[0-9a-f]+"), a);
        assertNotEquals(a, Randoms.hex(16), "a guessable secret is none");
        assertEquals(24, Randoms.bytes(24).length);
    }

    @Test
    void everyCallerSharesOneGenerator() {
        assertSame(Randoms.shared(), Randoms.shared());
    }
}

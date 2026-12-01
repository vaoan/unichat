package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One network's login on one computer, as the vault carries it: its values are live secrets and never printed. */
class SharedSessionTest {
    private static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void itNeverPrintsAValue() {
        SharedSession s = new SharedSession("instagram", "1234", AT, false, Map.of("cookies", "sessionid=SECRET"));
        String text = s.toString();
        assertFalse(text.contains("SECRET"), text);
        assertTrue(text.contains("cookies"), text);
        assertTrue(text.contains("instagram") && text.contains("1234") && text.contains(AT.toString()) && text.contains("false"), text);
    }

    @Test
    void theHashIgnoresOrder() {
        Map<String, String> one = new LinkedHashMap<>();
        one.put("ct0", "made-up-ct0");
        one.put("auth_token", "made-up-auth");
        Map<String, String> other = new LinkedHashMap<>();
        other.put("auth_token", "made-up-auth");
        other.put("ct0", "made-up-ct0");
        assertEquals(new SharedSession("twitter", "1", AT, false, one).valuesHash(),
                new SharedSession("twitter", "1", AT.plusSeconds(60), false, other).valuesHash());
        assertEquals(Hashes.sha256("10:auth_token12:made-up-auth3:ct011:made-up-ct0"),
                new SharedSession("twitter", "1", AT, false, one).valuesHash(),
                "in name order, whatever order a map gives on this computer: another computer must get the same hash");
    }

    @Test
    void theHashTellsWhereOneValueEndsAndTheNextBegins() {
        assertNotEquals(new SharedSession("slack", "1", AT, false, Map.of("a", "bc", "d", "")).valuesHash(),
                new SharedSession("slack", "1", AT, false, Map.of("a", "b", "d", "c")).valuesHash());
        assertNotEquals(new SharedSession("slack", "1", AT, false, Map.of("a", "x")).valuesHash(),
                new SharedSession("slack", "1", AT, false, Map.of("a", "y")).valuesHash());
    }

    @Test
    void aGoneOneHasNoValuesAndItsKeyNamesTheAccount() {
        SharedSession gone = SharedSession.gone("discord", "42", AT);
        assertTrue(gone.gone());
        assertTrue(gone.fields().isEmpty());
        assertEquals("discord/42", gone.key());
        assertEquals(AT, gone.at());
    }

    @Test
    void itsValuesCantBeChangedFromOutside() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("token", "made-up");
        SharedSession s = new SharedSession("discord", "42", AT, false, fields);
        fields.put("token", "changed");
        assertEquals("made-up", s.fields().get("token"));
        assertThrows(UnsupportedOperationException.class, () -> s.fields().put("x", "y"));
    }
}

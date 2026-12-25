package app.unichat.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What a sign-in sent is hidden wherever the bridge's words repeat it, whole and in the forms a bridge quotes it in. */
class SentValuesTest {
    @Test
    void aValueInsideAnotherIsHiddenWhole() {
        SentValues sent = new SentValues();
        sent.add(List.of("12345678", "12345678%3AsecretPart%3A1"));
        String said = sent.hide("Invalid value for sessionid: `12345678%3AsecretPart%3A1`");
        assertFalse(said.contains("secretPart"), said);
    }

    @Test
    void aQuotedValueIsHiddenBareAndEscapedToo() {
        SentValues sent = new SentValues();
        sent.add(List.of("\"ajax:5551234\""));
        assertFalse(sent.hide("JSESSIONID ajax:5551234 refused").contains("ajax:5551234"));
        assertFalse(sent.hide("{\"JSESSIONID\":\"\\\"ajax:5551234\\\"\"}").contains("ajax:5551234"));
    }

    /** A bridge decodes a cookie (Go's PathUnescape: %XX only) before it quotes the one it refuses. */
    @Test
    void aValueIsHiddenAsTheBridgeDecodesIt() {
        SentValues sent = new SentValues();
        sent.add(List.of("123%3Aabc+def%3Axyz"));
        String said = sent.hide("Invalid value for sessionid: `123:abc+def:xyz` doesn't match regex");
        assertFalse(said.contains("abc+def"), said);
    }

    @Test
    void aShortValueIsntKept() {
        SentValues sent = new SentValues();
        sent.add(List.of("no"));
        assertEquals("no luck", sent.hide("no luck"));
    }
}

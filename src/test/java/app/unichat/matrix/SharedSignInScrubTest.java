package app.unichat.matrix;

import app.unichat.support.SharedSession;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the shared sign-in logs and tells of a failure never carries a value, in whatever form a bridge repeats it. */
class SharedSignInScrubTest {
    /** A cookie as the vault keeps it: percent-encoded, with a quote (SessionFields allows any printable character). */
    private static final String XS = "12%3Aab\"cd%2C";
    private static final SharedSession S = new SharedSession("facebook", "4242", Instant.EPOCH, false, Map.of("xs", XS));

    @Test
    void aValueIsTakenOutAsStoredDecodedEncodedOrQuoted() {
        assertEquals("bad …", SharedSignIn.scrub("bad " + XS, S));
        assertEquals("bad …", SharedSignIn.scrub("bad 12:ab\"cd,", S), "URL-decoded");
        assertEquals("bad …", SharedSignIn.scrub("bad 12%253Aab%22cd%252C", S), "URL-encoded");
        assertEquals("invalid cookie \"…\"", SharedSignIn.scrub("invalid cookie \"12%3Aab\\\"cd%2C\"", S), "Go's %q");
    }

    @Test
    void theLoggedReasonIsOneLine() {
        assertEquals("MatrixException: a b c", SharedSignIn.why(new MatrixException(0, null, "a\nb\r\tc"), S));
        assertEquals("IllegalStateException", SharedSignIn.why(new IllegalStateException(), S));
    }
}

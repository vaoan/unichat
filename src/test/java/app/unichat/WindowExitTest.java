package app.unichat;

import app.unichat.support.Redactor;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The core says how the window's program it started ended ({@link CoreMain#sayWhenEnded}): a crash's code tells it
 * from a close, which on Windows nothing in the log did.
 */
class WindowExitTest {
    /** A program that has ended with {@code code}: no process runs. */
    private static final class Ended extends Process {
        private final int code;

        Ended(int code) { this.code = code; }

        @Override public OutputStream getOutputStream() { return OutputStream.nullOutputStream(); }
        @Override public InputStream getInputStream() { return InputStream.nullInputStream(); }
        @Override public InputStream getErrorStream() { return InputStream.nullInputStream(); }
        @Override public int waitFor() { return code; }
        @Override public int exitValue() { return code; }
        @Override public void destroy() {
            // it has already ended
        }
        @Override public CompletableFuture<Process> onExit() { return CompletableFuture.completedFuture(this); }
    }

    /** A window that ended as asked says 0. */
    @Test
    void aWindowThatEndedAsAskedSaysZero() throws Exception {
        List<String> said = new CopyOnWriteArrayList<>();
        CoreMain.sayWhenEnded(new Ended(0), said::add).get();
        assertEquals(List.of("The Java window's program ended with code 0."), said);
    }

    /**
     * Windows' crash (0xC0000005, an access violation) is a 10-digit number the log would hide as a phone number: it's
     * said in hex, in halves the log keeps.
     */
    @Test
    void aCrashsCodeIsSaidInHexAndKeptByTheLog() throws Exception {
        List<String> said = new CopyOnWriteArrayList<>();
        CoreMain.sayWhenEnded(new Ended(0xC0000005), said::add).get();
        assertEquals(List.of("The Java window's program ended with code 0xC000_0005."), said);
        assertEquals(said.getFirst(), Redactor.redact(said.getFirst()), "the log keeps it as it is");
    }

    /** A signal's code (143 after SIGTERM, 137 after a kill) and small ones stay as they are. */
    @Test
    void smallCodesStayAsTheyAre() {
        assertEquals("143", CoreMain.exitCode(143));
        assertEquals("-1", CoreMain.exitCode(-1));
        assertEquals("999999", CoreMain.exitCode(999_999));
        assertEquals("0x000F_4240", CoreMain.exitCode(1_000_000));
        assertEquals("0x8000_0000", CoreMain.exitCode(Integer.MIN_VALUE));
    }
}

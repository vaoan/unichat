package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A thread that was interrupted starts no program (on every system: {@code ProcessesTest}'s others need sh). */
class ProcessesInterruptedTest {
    /**
     * A video's copy cancelled before its ffmpeg started still started it: killed at once, but open on the video for a
     * moment, and on Windows a test's folder couldn't be deleted. A program that doesn't exist shows whether a start was
     * tried: started, it fails with "Cannot run program" (an IOException); never started, it's the interrupt.
     */
    @Test
    void anInterruptedThreadStartsNoProgram() {
        List<String> none = List.of("unichat-no-such-program-" + System.nanoTime());
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> Processes.quiet(none, null, 60), "no start tried");
            assertTrue(Thread.currentThread().isInterrupted(), "the interrupt is left for the caller");
        } finally {
            boolean _ = Thread.interrupted(); // the next test's thread isn't interrupted
        }
    }
}

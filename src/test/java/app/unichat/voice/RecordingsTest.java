package app.unichat.voice;

import app.unichat.api.Recording;
import app.unichat.model.VoiceNote;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window's voice notes: recorded by the core from its microphone, and the cleaner's switch. */
class RecordingsTest {
    /** A second of a loud square wave, then the end. */
    private static final class Second implements PcmSource {
        private int left = 16_000;

        @Override public int rate() { return 16_000; }

        @Override
        public int read(short[] into) {
            if (left <= 0) return -1;
            int n = Math.min(into.length, left);
            for (int i = 0; i < n; i++) into[i] = (short) ((i / 20) % 2 == 0 ? 8_000 : -8_000);
            left -= n;
            return n;
        }

        @Override public void close() { /* nothing held */ }
    }

    @Test
    void aRecordingFromTheMicrophoneEndsInANoteOnDisk() throws Exception {
        Recording r = new Recordings(Second::new).record();
        r.start();
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!((VoiceRecorder) r).ended()) { // the second runs out by itself
            if (System.nanoTime() > deadline) throw new AssertionError("the recording never ended");
            Thread.onSpinWait();
        }
        VoiceNote note = r.stop();
        assertTrue(Files.size(note.file()) > 0, "written");
        assertTrue(r.anySound());
        r.deleteRaw();
        Files.deleteIfExists(note.file());
    }

    @Test
    void aMicrophoneThatCantOpenSaysWhyAsAnIoProblem() {
        IOException e = assertThrows(IOException.class, () -> new Recordings(() -> { throw new IllegalStateException("busy"); }).record());
        assertEquals("busy", e.getMessage());
        IOException same = new IOException("none");
        assertEquals(same, assertThrows(IOException.class, () -> new Recordings(() -> { throw same; }).record()));
    }

    @Test
    void theCleanersSwitchIsTheSetting() {
        boolean was = VoiceEnhancer.enabled();
        try {
            Recordings.ROLE.setEnhancerOn(false);
            assertFalse(Recordings.ROLE.enhancerOn());
            assertFalse(VoiceEnhancer.enabled());
            Recordings.ROLE.setEnhancerOn(true);
            assertTrue(Recordings.ROLE.enhancerOn());
        } finally {
            VoiceEnhancer.setEnabled(was);
        }
    }
}

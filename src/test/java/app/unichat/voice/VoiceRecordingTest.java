package app.unichat.voice;

import app.unichat.Present;
import app.unichat.model.VoiceNote;
import app.unichat.codec.OggOpus;
import java.io.IOException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoiceRecordingTest {
    @TempDir Path dir;

    /** A tone, as fast as it's asked for, for {@code seconds}. */
    private static final class Tone implements PcmSource {
        private final int rate;
        private final double hz;
        private final long total;
        private long at;
        private volatile boolean closed;
        /** Counted down by the first read: the recording is under way. */
        final CountDownLatch reading = new CountDownLatch(1);

        Tone(int rate, double hz, double seconds) {
            this.rate = rate;
            this.hz = hz;
            this.total = (long) (rate * seconds);
        }

        @Override public int rate() { return rate; }

        @Override
        public int read(short[] into) {
            reading.countDown();
            if (closed || at >= total) return -1;
            int n = (int) Math.min(into.length, total - at);
            for (int i = 0; i < n; i++, at++) into[i] = (short) (hz == 0 ? 0 : 12_000 * Math.sin(2 * Math.PI * hz * at / rate));
            return n;
        }

        @Override public void close() { closed = true; }
    }

    private VoiceNote record(PcmSource source) throws IOException, IllegalAccessException, InterruptedException, NoSuchFieldException {
        VoiceRecorder r = new VoiceRecorder(source, dir.resolve("nota.ogg"));
        r.start();
        awaitEnd(r);
        return r.stop();
    }

    /**
     * Until the recording stops by itself (its source ran out, or the limit): joins its thread, which is what
     * {@link VoiceRecorder#ended} looks at.
     */
    private static void awaitEnd(VoiceRecorder r) throws IllegalAccessException, InterruptedException, NoSuchFieldException {
        // VoiceRecorder offers no way to wait for its end; a future it completed on ending would spare this reflection.
        Field thread = VoiceRecorder.class.getDeclaredField("thread");
        thread.setAccessible(true); // NOPMD: AvoidAccessibilityAlteration, the test reaches a private part to check it
        ((Thread) thread.get(r)).join(); // lesson-ok: test-future-join (a thread)
    }

    private static double rms(Path wav) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(wav)).order(ByteOrder.LITTLE_ENDIAN);
        b.position(44);
        double sum = 0;
        long n = 0;
        while (b.remaining() >= 2) {
            double v = b.getShort();
            sum += v * v;
            n++;
        }
        return Math.sqrt(sum / Math.max(1, n));
    }

    @Test
    void whatIsRecordedDecodesBackToTheSameLengthWithSound() throws Exception {
        VoiceNote note = record(new Tone(48_000, 440, 2));
        assertEquals(2000, (float) note.durationMs(), 40);
        assertTrue(OggOpus.isOggOpus(note.file()));
        Path wav = dir.resolve("vuelta.wav");
        OggOpus.toPlayableWav(note.file(), wav);
        double seconds = (Files.size(wav) - 44) / 96_000.0;
        assertTrue(seconds > 1.9 && seconds < 2.1, "seconds " + seconds);
        assertTrue(rms(wav) > 2000, "it isn't silence: " + rms(wav));
    }

    @Test
    void lowerMicrophoneRatesWorkToo() throws Exception {
        VoiceNote note = record(new Tone(16_000, 440, 1));
        assertEquals(1000, (float) note.durationMs(), 40);
        Path wav = dir.resolve("vuelta.wav");
        OggOpus.toPlayableWav(note.file(), wav);
        double seconds = (Files.size(wav) - 44) / 96_000.0;
        assertTrue(seconds > 0.9 && seconds < 1.1, "seconds " + seconds);
    }

    /** Someone else's reader is the real proof: page checksums and headers have to be right. */
    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void ffmpegAcceptsTheFileWithoutComplaint() throws Exception {
        Path ffmpeg = Present.orSkip(app.unichat.codec.Ffmpeg.find(), "no ffmpeg");
        VoiceNote note = record(new Tone(48_000, 440, 1));
        Process p = new ProcessBuilder(ffmpeg.toString(), "-v", "error", "-i", note.file().toString(), "-f", "null", "-").redirectErrorStream(true).start();
        String complaints = new String(p.getInputStream().readAllBytes(), UTF_8);
        assertEquals(0, p.waitFor(), complaints);
        assertEquals("", complaints.strip());
    }

    @Test
    void theWaveformHasAtMost64BarsOnItsScale() throws Exception {
        VoiceNote note = record(new Tone(48_000, 440, 3));
        assertEquals(64, note.waveform().size());
        assertTrue(note.waveform().stream().allMatch(v -> v >= 0 && v <= 1024));
        assertTrue(note.waveform().stream().anyMatch(v -> v > 200));
        assertEquals(List.of(1024), VoiceEncoder.waveform(List.of(32767)));
    }

    @Test
    void pureSilenceIsNoticed() throws Exception {
        VoiceRecorder silent = new VoiceRecorder(new Tone(48_000, 0, 1), dir.resolve("s.ogg"));
        silent.start();
        awaitEnd(silent);
        assertFalse(silent.anySound());
        silent.stop();
        VoiceRecorder heard = new VoiceRecorder(new Tone(48_000, 440, 1), dir.resolve("h.ogg"));
        heard.start();
        awaitEnd(heard);
        assertTrue(heard.anySound());
        heard.stop();
    }

    @Test
    void cancellingLeavesNoFile() throws Exception {
        Path f = dir.resolve("c.ogg");
        Tone tone = new Tone(48_000, 440, 60); // NOPMD: CloseResource, the recorder closes its source
        VoiceRecorder r = new VoiceRecorder(tone, f);
        r.start();
        tone.reading.await();
        r.cancel();
        assertFalse(Files.exists(f));
    }

    @Test
    void itStopsByItselfAtTheLimit() throws Exception {
        VoiceRecorder r = new VoiceRecorder(new Tone(48_000, 440, 60), dir.resolve("l.ogg"), 1000);
        r.start();
        awaitEnd(r);
        assertTrue(r.ended());
        assertEquals(1000, (float) r.stop().durationMs(), 40);
    }

    /**
     * What it says as it goes: how long and how loud, its raw samples and their rate; a last part of a frame is kept,
     * padded with silence to the frame's end (CI's coverage of voice was under its floor: none of these was tested).
     */
    @Test
    void itSaysHowLongAndHowLoudAsItGoesAndKeepsALastPartOfAFrame() throws Exception {
        VoiceRecorder r = new VoiceRecorder(new Tone(48_000, 440, 2.005), dir.resolve("n.ogg")); // 100 frames of 20 ms and a quarter
        assertEquals(48_000, r.rate());
        assertEquals(dir.resolve("n.ogg.pcm"), r.raw());
        r.start();
        awaitEnd(r);
        assertEquals(2000, r.durationMs(), "the whole frames read");
        assertTrue(r.level() > 0.3 && r.level() < 0.4, "a tone at 12 000 of 32 767: " + r.level());
        VoiceNote note = r.stop();
        assertEquals(2020, note.durationMs(), "the last quarter frame kept, as a frame");
        assertEquals(96_240L * 2, Files.size(r.raw()), "every sample raw, two bytes each");
    }

    /** A microphone failing mid-way: stopping says why, never a note cut short as if it were whole. */
    @Test
    void aSourceThatFailsMakesTheStopSayWhy() throws Exception {
        PcmSource failing = new PcmSource() { // NOPMD: CloseResource, the recorder closes its source
            @Override public int rate() { return 48_000; }

            @Override public int read(short[] into) throws IOException { throw new IOException("el micrófono se fue"); }

            @Override public void close() { /* nothing held */ }
        };
        VoiceRecorder r = new VoiceRecorder(failing, dir.resolve("f.ogg"));
        r.start();
        awaitEnd(r);
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, r::stop);
        assertEquals("el micrófono se fue", e.getMessage());
    }

    /** With the cleaner off, improving gives the note as it was recorded, at once. */
    @Test
    void improvingWithTheCleanerOffGivesTheNoteAsRecorded() throws Exception {
        boolean was = VoiceEnhancer.enabled();
        VoiceEnhancer.setEnabled(false);
        try {
            VoiceRecorder r = new VoiceRecorder(new Tone(48_000, 440, 0.5), dir.resolve("o.ogg"));
            r.start();
            awaitEnd(r);
            VoiceNote note = r.stop();
            org.junit.jupiter.api.Assertions.assertSame(note, r.improve(note, p -> { }, () -> { }).get());
        } finally {
            VoiceEnhancer.setEnabled(was);
        }
    }
}

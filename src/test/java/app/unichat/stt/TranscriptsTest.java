package app.unichat.stt;

import app.unichat.api.Transcript;

import app.unichat.Present;
import app.unichat.support.PathParts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class TranscriptsTest {
    private static void await(Transcripts t, String url) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        t.addListener(() -> {
            Transcript s = t.state(url);
            if (s instanceof Transcript.Done || s instanceof Transcript.Failed) done.countDown();
        });
        if (t.state(url) instanceof Transcript.Done || t.state(url) instanceof Transcript.Failed) return;
        done.await();
    }

    @Test
    void eachNoteIsTranscribedOnceAndRemembered(@TempDir Path dir) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            runs.incrementAndGet();
            status.accept("Transcribiendo…");
            return "llego a las doce";
        });
        t.audioFrom(TranscriptsTest::audio);
        assertNull(t.state("mxc://s/a"));
        t.request("mxc://s/a");
        await(t, "mxc://s/a");
        assertEquals("llego a las doce", ((Transcript.Done) Present.of(t.state("mxc://s/a"))).text());

        t.request("mxc://s/a");
        assertEquals(1, runs.get(), "done notes aren't transcribed again");
        Transcripts later = new Transcripts(dir, (audio, status) -> { throw new AssertionError("not needed"); });
        later.audioFrom(TranscriptsTest::audio);
        assertEquals("llego a las doce", ((Transcript.Done) Present.of(later.state("mxc://s/a"))).text(), "kept on disk");
    }

    @Test
    void awaitingGivesTheTextOrNullOnFailureOrDelay(@TempDir Path dir) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch slowDownloaded = new CountDownLatch(1);
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            if (audio.endsWith("slow.ogg")) {
                slowDownloaded.countDown(); // its audio is in hand: a download asked for later isn't its
                release.await();
            }
            if (audio.endsWith("bad.ogg")) throw new java.io.IOException("no");
            return "nos vemos";
        });
        t.audioFrom(TranscriptsTest::audio);
        // Only the slow one is about the limit: the others may take what they take.
        java.time.Duration wait = java.time.Duration.ofDays(1);
        assertEquals("nos vemos", t.await("mxc://s/ok", wait));
        assertNull(t.await("mxc://s/bad", wait));
        // Held until released: with no time left to wait it can't be there, whatever the machine's speed.
        assertNull(t.await("mxc://s/slow", java.time.Duration.ZERO));
        // Only once the slow one has its audio: swapped before, the worker downloaded it from the throwing one.
        slowDownloaded.await();
        t.audioFrom(u -> { throw new AssertionError("done already"); });
        release.countDown();
        assertEquals("nos vemos", t.await("mxc://s/ok", wait));
        // The slow one still finishes and writes its file: waited for, or it raced the folder's deletion (a flaky test).
        await(t, "mxc://s/slow");
    }

    @Test
    void transcribingAheadDoesItOnceAndNeverRetriesAFailure(@TempDir Path dir) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            runs.incrementAndGet();
            if (audio.endsWith("bad.ogg")) throw new java.io.IOException("no");
            return "ya voy";
        });
        t.audioFrom(TranscriptsTest::audio);
        t.requestAhead("mxc://s/ok");
        await(t, "mxc://s/ok");
        assertEquals("ya voy", ((Transcript.Done) Present.of(t.state("mxc://s/ok"))).text(), "ready before anyone asks");
        t.requestAhead("mxc://s/bad");
        await(t, "mxc://s/bad");
        int before = runs.get();
        // Asked ahead on every update of the open chat: a note that failed isn't tried again and again.
        t.requestAhead("mxc://s/bad");
        t.requestAhead("mxc://s/ok");
        assertEquals(before, runs.get());
        assertInstanceOf(Transcript.Failed.class, t.state("mxc://s/bad"));
    }

    /**
     * A download or an engine that throws an Error (an AssertionError, a native library's LinkageError) leaves the note
     * failed, never "working" for good: the worker caught only Exceptions, and an await on it never ended.
     */
    @Test
    void anErrorLeavesTheNoteFailedAndTheNextOneGoesOn(@TempDir Path dir) throws Exception {
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            if (audio.endsWith("broken.ogg")) throw new LinkageError("no whisper library");
            return "sigue";
        });
        t.audioFrom(TranscriptsTest::audio);
        t.request("mxc://s/broken");
        t.request("mxc://s/next"); // after it on the one worker: once it's done, the broken one is too
        await(t, "mxc://s/next");
        assertEquals("no whisper library", assertInstanceOf(Transcript.Failed.class, t.state("mxc://s/broken")).error());
        assertEquals("sigue", assertInstanceOf(Transcript.Done.class, t.state("mxc://s/next")).text());
    }

    @Test
    void aFailureCanBeRetried(@TempDir Path dir) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            if (runs.incrementAndGet() == 1) throw new java.io.IOException("whisper-cli falló");
            return "ahora sí";
        });
        t.audioFrom(TranscriptsTest::audio);
        t.request("mxc://s/b");
        await(t, "mxc://s/b");
        assertEquals("whisper-cli falló", assertInstanceOf(Transcript.Failed.class, t.state("mxc://s/b")).error());

        t.request("mxc://s/b");
        await(t, "mxc://s/b");
        assertEquals("ahora sí", assertInstanceOf(Transcript.Done.class, t.state("mxc://s/b")).text());
    }

    /** The chat's update, the button and a draft can ask for the same note at once: it's transcribed once. */
    @Test
    void askedAtOnceFromSeveralThreadsItsTranscribedOnce(@TempDir Path dir) throws Exception {
        java.util.Map<String, AtomicInteger> runs = new java.util.concurrent.ConcurrentHashMap<>();
        Transcripts t = new Transcripts(dir, (audio, status) -> {
            runs.computeIfAbsent(PathParts.name(audio), k -> new AtomicInteger()).incrementAndGet();
            return "hola";
        });
        t.audioFrom(TranscriptsTest::audio);
        int askers = 8;
        for (int note = 0; note < 100; note++) {
            String url = "mxc://s/" + note;
            java.util.concurrent.CyclicBarrier together = new java.util.concurrent.CyclicBarrier(askers);
            List<Thread> threads = new java.util.ArrayList<>();
            for (int i = 0; i < askers; i++) {
                threads.add(Thread.ofPlatform().start(() -> {
                    try {
                        together.await();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    t.request(url);
                }));
            }
            for (Thread th : threads) th.join(); // lesson-ok: test-future-join (a thread)
            await(t, url);
        }
        CountDownLatch idle = new CountDownLatch(1);
        t.audioFrom(u -> {
            if (u.endsWith("/last")) idle.countDown();
            return audio(u);
        });
        t.request("mxc://s/last");
        idle.await(); // one worker in order: everything asked before has run
        await(t, "mxc://s/last");
        runs.forEach((note, n) -> assertEquals(1, n.get(), note + " transcribed " + n.get() + " times"));
    }

    /** A session that ended takes back where notes came from (the core held its service), never the next session's. */
    @Test
    void anEndedSessionsDownloadGoesAndTheNextOnesStays(@TempDir Path dir) throws Exception {
        Transcripts t = new Transcripts(dir, (audio, status) -> { throw new AssertionError("not needed"); });
        java.util.function.Function<String, CompletableFuture<Path>> first = TranscriptsTest::audio;
        java.util.function.Function<String, CompletableFuture<Path>> next = u -> CompletableFuture.completedFuture(Path.of("next.ogg"));
        t.audioFrom(first);
        t.audioGone(first);
        var failed = org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class,
                () -> t.download("mxc://s/a").get());
        assertInstanceOf(IllegalStateException.class, failed.getCause(), "no session to download from once it ended");

        t.audioFrom(first);
        t.audioFrom(next); // signed in again before the first ended
        t.audioGone(first);
        assertEquals(Path.of("next.ogg"), t.download("mxc://s/a").get(), "the session after it keeps saying where");
    }

    @Test
    void whisperMarkersAreNotText() {
        assertEquals("Hola, ¿cómo estás?", Transcriber.clean(" Hola,\n ¿cómo estás?\n"));
        assertEquals("", Transcriber.clean("[BLANK_AUDIO]\n"));
        assertEquals("sí", Transcriber.clean("[Música] sí"));
    }

    /** Where each test's note is: {@code mxc://s/<name>} is {@code <name>.ogg} in the folder the test reads. */
    private static CompletableFuture<Path> audio(String mediaUrl) {
        return CompletableFuture.completedFuture(Path.of(mediaUrl.substring(mediaUrl.lastIndexOf('/') + 1) + ".ogg"));
    }
}

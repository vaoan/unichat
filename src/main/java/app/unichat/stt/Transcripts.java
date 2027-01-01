package app.unichat.stt;

import app.unichat.api.Transcription;

import app.unichat.api.Transcript;

import app.unichat.support.I18n;
import app.unichat.support.Threads;
import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.Hashes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Transcripts of voice notes, keyed by the audio's media URL and kept on disk ({@code <data>/transcripts/}) so each
 * note is transcribed once. One at a time (Whisper uses several cores). Listeners run on the worker thread.
 */
public final class Transcripts implements Transcription {
    /** No session to download a note from: before the first starts, and once the last ended. */
    @SuppressWarnings("UnnecessaryLambda") // one instance: what a session's end puts back, told apart from the next session's
    private static final Function<String, CompletableFuture<Path>> NO_SESSION =
            url -> CompletableFuture.failedFuture(new IllegalStateException("No session to download the note from"));
    /** Downloads a note's audio: none until a session says where ({@link #audioFrom}). */
    private final java.util.concurrent.atomic.AtomicReference<Function<String, CompletableFuture<Path>>> audio =
            new java.util.concurrent.atomic.AtomicReference<>(NO_SESSION);


    @FunctionalInterface
    public interface Engine {
        String transcribe(Path audio, java.util.function.Consumer<String> status) throws Exception; // NOPMD: SignatureDeclareThrowsException, a callback: each engine (whisper, a test's) fails its own way
    }

    private static @Nullable Transcripts instance;

    private final Path dir;
    private final Engine engine;
    private final Map<String, Transcript> states = new ConcurrentHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Threads.daemon("transcriber"));

    Transcripts(Path dir, Engine engine) {
        this.dir = dir;
        this.engine = engine;
    }

    public static synchronized Transcripts get() {
        if (instance == null) instance = new Transcripts(Settings.get().dir().resolve("transcripts"), Transcriber::transcribe);
        return instance;
    }

    @Override
    public void addListener(Runnable r) { listeners.add(r); }
    @Override
    public void removeListener(Runnable r) { listeners.remove(r); }

    /** Null when this audio was never transcribed. */
    @Override
    public @Nullable Transcript state(@Nullable String mediaUrl) {
        if (mediaUrl == null) return null;
        Transcript s = states.get(mediaUrl);
        if (s != null) return s;
        Path f = file(mediaUrl);
        if (!Files.isRegularFile(f)) return null;
        try {
            Transcript done = new Transcript.Done(Files.readString(f, StandardCharsets.UTF_8));
            Transcript was = states.putIfAbsent(mediaUrl, done);
            return was == null ? done : was;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * {@link #request}, ahead of being needed (a draft will want it): asked on every update of the open chat, so a note
     * that failed isn't tried again here; the transcribe button and a draft still can.
     */
    @Override
    public void requestAhead(String mediaUrl) {
        if (state(mediaUrl) instanceof Transcript.Failed) return;
        request(mediaUrl);
    }

    /** Where a note's audio comes from: the session's service ({@code SessionCore}); none before a session starts. */
    public void audioFrom(Function<String, CompletableFuture<Path>> download) { audio.set(download); }

    /**
     * {@code download}'s session ended: notes come from no session from now, unless another said where since. The
     * transcripts are the core's, so what it held (the session's service) stayed for the rest of the run.
     */
    public void audioGone(Function<String, CompletableFuture<Path>> download) { audio.compareAndSet(download, NO_SESSION); }

    /** The note's audio, from where {@link #audioFrom} says. */
    public CompletableFuture<Path> download(String mediaUrl) { return audio.get().apply(mediaUrl); }

    /** Starts transcribing unless it's done or under way; {@link #audioFrom} downloads the note when its turn comes. */
    @Override
    public void request(String mediaUrl) {
        state(mediaUrl); // what's on disk counts as done
        Transcript queued = new Transcript.Working(I18n.t("stt.queued"));
        // Checked and claimed in one step: asked from two threads at once, both saw nothing and both transcribed it.
        if (states.compute(mediaUrl, (k, cur) -> cur instanceof Transcript.Done || cur instanceof Transcript.Working ? cur : queued) != queued) return;
        for (Runnable r : listeners) r.run();
        worker.execute(() -> {
            try {
                set(mediaUrl, new Transcript.Working(I18n.t("stt.downloadingAudio")));
                Path p = download(mediaUrl).get();
                String text = engine.transcribe(p, what -> set(mediaUrl, new Transcript.Working(what)));
                Files.createDirectories(dir);
                Files.writeString(file(mediaUrl), text, StandardCharsets.UTF_8);
                set(mediaUrl, new Transcript.Done(text));
            } catch (Exception | Error e) { // an Error too (a native library's LinkageError): else the note stayed "working" for good
                set(mediaUrl, new Transcript.Failed(Errors.message(e)));
            }
        });
    }

    /**
     * What {@code mediaUrl} says, transcribing it first if needed. Blocking; null if it fails or isn't done within
     * {@code timeout} (it carries on, and the next ask finds it).
     */
    @Override
    public @Nullable String await(String mediaUrl, java.time.Duration timeout) throws InterruptedException {
        CompletableFuture<@Nullable String> text = new CompletableFuture<>();
        Runnable check = () -> {
            Transcript s = state(mediaUrl);
            if (s instanceof Transcript.Done d) text.complete(d.text());
            else if (s instanceof Transcript.Failed) text.complete(null);
        };
        addListener(check);
        try {
            Transcript before = state(mediaUrl);
            if (before instanceof Transcript.Done d) return d.text();
            request(mediaUrl);
            check.run();
            return text.get(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            return null;
        } finally {
            removeListener(check);
        }
    }

    private void set(String mediaUrl, Transcript s) {
        states.put(mediaUrl, s);
        for (Runnable r : listeners) r.run();
    }

    private Path file(String mediaUrl) {
        return dir.resolve(Hashes.sha256(mediaUrl) + ".txt");
    }
}

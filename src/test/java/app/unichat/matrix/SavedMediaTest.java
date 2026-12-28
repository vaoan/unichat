package app.unichat.matrix;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedMediaTest {
    @TempDir Path temp;
    private final Map<String, Path> available = new HashMap<>();
    private final List<String> fetched = new CopyOnWriteArrayList<>();

    private SavedMedia saved(long retrySeconds) {
        return saved(retrySeconds, Runnable::run);
    }

    private SavedMedia saved(long retrySeconds, Executor io) {
        return new SavedMedia(temp.resolve("saved"), url -> {
            fetched.add(url);
            Path file = available.get(url);
            return file == null ? CompletableFuture.failedFuture(new IOException("the bridge lost it"))
                    : CompletableFuture.completedFuture(file);
        }, url -> "h" + url, io, retrySeconds);
    }

    private Path file(String name, String content) throws IOException {
        return Files.writeString(temp.resolve(name), content);
    }

    @Test
    void itKeepsItsOwnCopyEvenIfTheCacheLosesTheFile() throws Exception {
        Path cached = file("cacheada.webp", "sticker");
        available.put("a", cached);
        SavedMedia s = saved(60);
        s.keep(Set.of("a"));
        Files.delete(cached);
        Path copy = s.find("a");
        assertNotNull(copy);
        assertEquals("ha.webp", copy.getFileName().toString());
        assertEquals("sticker", Files.readString(copy));
    }

    @Test
    void whatsAlreadyCopiedIsNotFetchedAgainAfterARestart() throws Exception {
        available.put("a", file("a.png", "x"));
        saved(60).keep(Set.of("a"));
        fetched.clear();
        saved(60).keep(Set.of("a"));
        assertEquals(List.of(), fetched);
    }

    /**
     * A copy keeps the hash of what was saved: one that no longer matches it (cut short on disk, half there from a copy
     * between computers) is fetched again, once, when the favourites are kept (at start), on the work thread.
     */
    @Test
    void aCopyThatIsNoLongerWhatWasSavedIsFetchedAgainOnce() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        saved(60).keep(Set.of("a"));
        Path copy = app.unichat.Present.of(saved(60).find("a"));
        Files.writeString(copy, "stic");
        fetched.clear();
        SavedMedia next = saved(60); // the next start
        next.keep(Set.of("a"));
        assertEquals(List.of("a"), fetched, "fetched again, once");
        assertEquals("sticker", Files.readString(app.unichat.Present.of(next.find("a"))));
    }

    /** A copy saved before copies kept their hash is taken as it is, and checked from then on. */
    @Test
    void aCopyFromBeforeHashesIsTakenAndCheckedFromThenOn() throws Exception {
        Files.createDirectories(temp.resolve("saved"));
        Path old = Files.writeString(temp.resolve("saved").resolve("ha.webp"), "sticker");
        available.put("a", file("a.webp", "sticker"));
        saved(60).keep(Set.of("a"));
        assertEquals(List.of(), fetched, "taken as it is");
        Files.writeString(old, "other");
        saved(60).keep(Set.of("a"));
        assertEquals(List.of("a"), fetched, "changed since it was first checked: fetched again");
        assertEquals("sticker", Files.readString(app.unichat.Present.of(saved(60).find("a"))));
    }

    /** The hash beside a copy is never taken for the copy, whichever the folder lists first. */
    @Test
    void theHashBesideACopyIsNeverTakenForIt() throws Exception {
        Path dir = Files.createDirectories(temp.resolve("saved"));
        Files.writeString(dir.resolve("ha" + SavedMedia.HASH), "abc");
        assertNull(saved(60).find("a"), "a hash alone is no copy");
        Path copy = Files.writeString(dir.resolve("ha.webp"), "sticker");
        assertEquals(copy, saved(60).find("a"));
    }

    @Test
    void aFavouriteTakenOutLosesItsCopy() throws Exception {
        available.put("a", file("a.png", "x"));
        available.put("b", file("b.png", "y"));
        SavedMedia s = saved(60);
        s.keep(Set.of("a", "b"));
        s.keep(Set.of("b"));
        assertNull(s.find("a"));
        assertNotNull(s.find("b"));
    }

    @Test
    void aListThatStartsEmptyDeletesNothing() throws Exception {
        available.put("a", file("a.png", "x"));
        saved(60).keep(Set.of("a"));
        SavedMedia afterDamage = saved(60);
        afterDamage.keep(Set.of());
        assertNotNull(afterDamage.find("a"), "a damaged list isn't the person removing them");
    }

    @Test
    void whatCouldNotBeFetchedIsTriedAgain() throws Exception {
        // What runs here runs at once; the retry, which comes from the delay's own thread, waits for the test.
        Thread test = Thread.currentThread();
        BlockingQueue<Runnable> retries = new LinkedBlockingQueue<>();
        SavedMedia s = saved(0, task -> {
            if (Thread.currentThread() == test) task.run();
            else retries.add(task);
        });
        available.put("b", file("b.png", "y"));
        Path later = file("a.png", "x");
        s.keep(Set.of("a", "b"));
        assertNotNull(s.find("b"), "one that fails doesn't stop the others");
        available.put("a", later);
        retries.take().run();
        assertNotNull(s.find("a"));
        assertTrue(fetched.stream().filter("a"::equals).count() >= 2);
    }

    @Test
    @SuppressWarnings("NullAway") // no homeserver: what this checks never reaches it
    void theDownloaderPrefersTheCopyAndAsksNobody() throws Exception {
        String url = "mxc://media-telegram.localhost/perdido";
        Path dir = app.unichat.settings.Settings.dataDir().resolve("media-library");
        Files.createDirectories(dir);
        Path copy = Files.writeString(dir.resolve(app.unichat.support.Hashes.sha256(MediaDownloader.cacheKey(url, 0, 0)) + ".webp"), "x");
        try (var io = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            assertEquals(copy, new MediaDownloader(null, io).media(url, 200, 200).get());
        } finally {
            Files.delete(copy);
        }
    }
}

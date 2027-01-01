package app.unichat.matrix;

import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedMediaTest {
    @TempDir Path temp;
    private final Map<String, Path> available = new HashMap<>();
    private final List<String> fetched = new CopyOnWriteArrayList<>();
    /** Every one this test made, stopped once it ends: a retry a minute on never outlives its test (and its folder). */
    private final List<SavedMedia> owned = new CopyOnWriteArrayList<>();

    private SavedMedia own(SavedMedia s) {
        owned.add(s);
        return s;
    }

    @AfterEach
    void stopWhatWasMade() {
        owned.forEach(SavedMedia::stop);
    }

    private SavedMedia saved(long retrySeconds) {
        return saved(retrySeconds, Runnable::run);
    }

    private SavedMedia saved(long retrySeconds, Executor io) {
        return own(new SavedMedia(temp.resolve("saved"), url -> {
            fetched.add(url);
            Path file = available.get(url);
            return file == null ? CompletableFuture.failedFuture(new IOException("the bridge lost it"))
                    : CompletableFuture.completedFuture(file);
        }, url -> "h" + url, io, retrySeconds));
    }

    /** What the preview maker was asked to make, each copy's name; it writes a GIF unless {@link #noPreview}. */
    private final List<String> previewed = new CopyOnWriteArrayList<>();
    private boolean noPreview;

    private SavedMedia withPreviews() {
        return own(new SavedMedia(temp.resolve("saved"), url -> {
            fetched.add(url);
            Path file = available.get(url);
            return file == null ? CompletableFuture.failedFuture(new IOException("the bridge lost it"))
                    : CompletableFuture.completedFuture(file);
        }, url -> "h" + url, Runnable::run, 60, (copy, out) -> {
            previewed.add(String.valueOf(copy.getFileName()));
            if (noPreview) return null;
            try {
                return Files.writeString(out.resolveSibling(out.getFileName() + ".gif"), "preview of " + Files.readString(copy));
            } catch (IOException e) {
                return null;
            }
        }, Runnable::run));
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
        assertEquals("ha.webp", String.valueOf(copy.getFileName()));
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

    /** Its session ended: a retry already on its way fetches nothing, and nothing new is kept. */
    @Test
    void aStoppedSaveTriesNothingAgainAndKeepsNothingNew() throws Exception {
        Thread test = Thread.currentThread();
        BlockingQueue<Runnable> retries = new LinkedBlockingQueue<>();
        SavedMedia s = saved(0, task -> {
            if (Thread.currentThread() == test) task.run();
            else retries.add(task);
        });
        s.keep(Set.of("a"));
        assertEquals(List.of("a"), fetched, "fetched once, and failed");
        s.stop();
        available.put("a", file("a.png", "x"));
        retries.take().run(); // the retry that was on its way when the session ended
        s.keep(Set.of("a", "b"));
        assertEquals(List.of("a"), fetched, "nothing goes through the client of a session that ended");
        assertNull(s.find("a"));
    }

    /**
     * The Matrix session stops its favourites' copies with everything else it runs: once stopped (its work threads gone
     * too, here), a keep asks them for nothing (one that did would be refused, {@link java.util.concurrent.RejectedExecutionException}).
     */
    @Test
    void aSessionStoppedStopsItsFavouritesCopies() {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:9", "@me:x", "t");
        svc.stop();
        svc.core().io.shutdown();
        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> svc.keepSaved(Set.of("mxc://localhost/favourite")), "a keep of a session that ended");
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

    /**
     * A favourite's copy that came from another computer (its address is that computer's server's) gets its preview as it
     * comes: drawn at once, without waiting for the next keep.
     */
    @Test
    void aCopyFromAnotherComputerGetsItsPreviewAsItArrives() throws Exception {
        SavedMedia s = withPreviews();
        s.keep(Set.of("a")); // its address isn't on this server: it can't be fetched
        assertNull(s.find("a"));
        Files.createDirectories(temp.resolve("saved"));
        Files.writeString(temp.resolve("saved").resolve("ha.webp"), "sticker"); // the cloud brought it
        s.arrived(Set.of("ha.webp"));
        assertEquals("preview of sticker", Files.readString(app.unichat.Present.of(s.preview("a"))));
        s.arrived(Set.of("hb.webp")); // no favourite's: nothing made
        s.arrived(Set.of("hab")); // nor a name that only starts like one
        assertEquals(List.of("ha.webp"), previewed);
    }

    /**
     * Which favourites have their copy is known without reading a file, and who hears the copies is told once a round
     * they grew: copies come from another computer, found at start, or saved here; never for what was already known.
     */
    @Test
    void whoHearsTheCopiesIsToldOnceARoundTheyGrew() throws Exception {
        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        SavedMedia s = withPreviews();
        s.onCopies(told::incrementAndGet);
        s.keep(Set.of("a", "b")); // neither can be fetched here
        assertEquals(0, told.get());
        Files.createDirectories(temp.resolve("saved"));
        Files.writeString(temp.resolve("saved").resolve("ha.webp"), "uno");
        Files.writeString(temp.resolve("saved").resolve("hb.webm"), "dos");
        assertFalse(s.hasCopy("a") || s.hasCopy("b"), "not seen yet");
        s.arrived(Set.of("ha.webp", "hb.webm", "hz.webp"));
        assertEquals(1, told.get(), "once for the round");
        assertTrue(s.hasCopy("a") && s.hasCopy("b"));
        s.arrived(Set.of("ha.webp"));
        assertEquals(1, told.get(), "nothing new");

        SavedMedia next = withPreviews(); // the next start
        java.util.concurrent.atomic.AtomicInteger atStart = new java.util.concurrent.atomic.AtomicInteger();
        next.onCopies(atStart::incrementAndGet);
        available.put("c", file("c.png", "tres"));
        next.keep(Set.of("a", "b", "c"));
        assertEquals(1, atStart.get(), "found and saved, once");
        assertTrue(next.hasCopy("a") && next.hasCopy("c"));
        next.keep(Set.of("a", "b"));
        assertFalse(next.hasCopy("c"), "no favourite any more: its copy went");
        assertEquals(1, atStart.get());
    }

    /** A copy that came while its foreign address was being fetched is saved: never counted as missing. */
    @Test
    void aCopyThatCameWhileItsFetchFailedIsNeverCountedMissing() throws Exception {
        CompletableFuture<Path> coming = new CompletableFuture<>();
        SavedMedia s = own(new SavedMedia(temp.resolve("saved"), url -> {
            fetched.add(url);
            return coming;
        }, url -> "h" + url, Runnable::run, 0));
        CompletableFuture<Long> round = s.copyMissing(Set.of("a"), 0);
        Files.createDirectories(temp.resolve("saved"));
        Files.writeString(temp.resolve("saved").resolve("ha.webp"), "sticker"); // the cloud brought it meanwhile
        coming.completeExceptionally(new IOException("not on this server"));
        assertEquals(0L, round.get(), "it has its copy");
        assertEquals(List.of("a"), fetched);
    }

    /** Each favourite's copy gets a very small preview of what it is, made once: not again at the next keep, nor at the next start. */
    @Test
    void aFavouriteGetsAPreviewMadeOnce() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        available.put("b", file("b.png", "still"));
        SavedMedia s = withPreviews();
        s.keep(Set.of("a"));
        Path preview = app.unichat.Present.of(s.preview("a"));
        assertEquals("preview of sticker", Files.readString(preview));
        s.keep(Set.of("a", "b"));
        withPreviews().keep(Set.of("a", "b")); // the next start
        assertEquals(List.of("ha.webp", "hb.png"), previewed, "each made once");
        assertNotNull(s.preview("b"));
        assertEquals("ha.webp", app.unichat.Present.of(s.find("a")).getFileName().toString(), "the preview is never taken for the copy");
    }

    /** A favourite saved before previews (its copy already there) gets one at the next start, without fetching it again. */
    @Test
    void anExistingFavouriteWithoutAPreviewGetsOne() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        saved(60).keep(Set.of("a")); // before previews
        fetched.clear();
        SavedMedia s = withPreviews();
        assertNull(s.preview("a"));
        s.keep(Set.of("a"));
        assertNotNull(s.preview("a"));
        assertEquals(List.of(), fetched, "made of the copy it has");
    }

    @Test
    void aFavouriteTakenOutLosesItsPreview() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        available.put("b", file("b.webp", "other"));
        SavedMedia s = withPreviews();
        s.keep(Set.of("a", "b"));
        Path preview = app.unichat.Present.of(s.preview("a"));
        s.keep(Set.of("b"));
        assertNull(s.preview("a"));
        assertTrue(Files.notExists(preview));
    }

    /** A copy no preview can be made of (broken, too big) is tried once a run, not at every keep; nothing breaks. */
    @Test
    void aCopyWithoutAPossiblePreviewIsTriedOnceARun() throws Exception {
        noPreview = true;
        available.put("a", file("a.webp", "broken"));
        available.put("b", file("b.webp", "other"));
        SavedMedia s = withPreviews();
        s.keep(Set.of("a"));
        s.keep(Set.of("a", "b"));
        assertNull(s.preview("a"));
        assertNotNull(s.find("a"), "its copy is kept all the same");
        assertEquals(List.of("ha.webp", "hb.webp"), previewed);
    }

    /** A copy fetched again (no longer what was saved) gets a new preview: the old one went with it. */
    @Test
    void aCopyFetchedAgainGetsANewPreview() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        withPreviews().keep(Set.of("a"));
        Files.writeString(app.unichat.Present.of(saved(60).find("a")), "stic");
        available.put("a", file("a2.webp", "new sticker"));
        SavedMedia next = withPreviews();
        next.keep(Set.of("a"));
        assertEquals("preview of new sticker", Files.readString(app.unichat.Present.of(next.preview("a"))));
    }

    /** The real maker: a picture's copy gets a small PNG of it. */
    @Test
    void theRealMakerMakesAPreviewOfAPicture() throws Exception {
        Path png = temp.resolve("big.png");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(512, 512, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        available.put("a", png);
        SavedMedia s = own(new SavedMedia(temp.resolve("saved"), url -> CompletableFuture.completedFuture(available.get(url)), url -> "h" + url,
                Runnable::run, 60, app.unichat.codec.StickerPreviews::make, Runnable::run));
        s.keep(Set.of("a"));
        Path preview = app.unichat.Present.of(s.preview("a"));
        assertEquals(64, javax.imageio.ImageIO.read(preview.toFile()).getWidth());
    }

    /**
     * Two keeps close together (the list changing twice at start) run on the work threads at once: a favourite's preview
     * is still made once, never by both into one half-written file.
     */
    @Test
    void twoKeepsAtOnceMakeOnePreview() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        withPreviews().keep(Set.of("a")); // its copy and preview
        Files.delete(app.unichat.Present.of(withPreviews().preview("a")));
        previewed.clear();
        java.util.concurrent.CountDownLatch inside = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        List<String> made = new CopyOnWriteArrayList<>();
        java.util.concurrent.Semaphore finished = new java.util.concurrent.Semaphore(0);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            Executor io = task -> {
                try {
                    pool.execute(() -> {
                        task.run();
                        finished.release();
                    });
                } catch (java.util.concurrent.RejectedExecutionException afterTheTest) {
                    // a retry of "b", which never comes, after the pool closed
                }
            };
            SavedMedia s = own(new SavedMedia(temp.resolve("saved"), url -> CompletableFuture.failedFuture(new IOException("none")),
                    url -> "h" + url, io, 60, (copy, out) -> {
                made.add(String.valueOf(copy.getFileName()));
                inside.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }, io));
            s.keep(Set.of("a"));
            inside.await(); // the first is making it
            s.keep(Set.of("a", "b"));
            finished.acquire(2); // the two keeps' own work, done while the first preview waits
            release.countDown();
        }
        assertEquals(List.of("ha.webp"), made);
    }

    /** A maker that waits for {@code release} before writing a preview, run on a thread of its own; {@code done} counts what it finished. */
    private SavedMedia slowPreviews(java.util.concurrent.CountDownLatch inside, java.util.concurrent.CountDownLatch release,
                                    java.util.concurrent.Semaphore done, java.util.concurrent.ExecutorService previewIo) {
        Executor counted = task -> previewIo.execute(() -> {
            try {
                task.run();
            } finally {
                done.release();
            }
        });
        return own(new SavedMedia(temp.resolve("saved"), url -> {
            Path file = available.get(url);
            return file == null ? CompletableFuture.failedFuture(new IOException("none")) : CompletableFuture.completedFuture(file);
        }, url -> "h" + url, Runnable::run, 60, (copy, out) -> {
            inside.countDown();
            try {
                release.await();
                return Files.writeString(out.resolveSibling(out.getFileName() + ".gif"), "preview");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (IOException e) {
                return null;
            }
        }, counted));
    }

    /** A preview takes long (a stranger's sticker can take its tools a minute): the work thread, which downloads chats' media, never waits for it. */
    @Test
    void aSlowPreviewNeverHoldsTheWorkThread() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        var inside = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try (var previewIo = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            SavedMedia s = slowPreviews(inside, release, new java.util.concurrent.Semaphore(0), previewIo);
            s.keep(Set.of("a")); // came back: had it made the preview itself, it would wait here for good
            inside.await();
            assertNotNull(s.find("a"));
            release.countDown();
        }
    }

    /** Taken out while its preview is being made: the preview made after is removed with its copy, nothing is left. */
    @Test
    void aFavouriteTakenOutWhileItsPreviewIsMadeLeavesNothing() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        available.put("b", file("b.webp", "other"));
        var inside = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var done = new java.util.concurrent.Semaphore(0);
        try (var previewIo = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            SavedMedia s = slowPreviews(inside, release, done, previewIo);
            Thread keeping = Thread.ofVirtual().start(() -> s.keep(Set.of("a")));
            inside.await(); // a's preview is being made
            Thread taking = Thread.ofVirtual().start(() -> s.keep(Set.of("b")));
            taking.join(); // lesson-ok: test-future-join (a Thread): took a out while its preview is being made
            release.countDown();
            keeping.join(); // lesson-ok: test-future-join (a Thread)
            done.acquire(2); // both previews made
        }
        try (var left = Files.list(temp.resolve("saved").resolve(SavedMedia.PREVIEWS))) {
            assertEquals(List.of("hb.gif"), left.map(p -> String.valueOf(p.getFileName())).toList());
        }
        assertNull(withPreviews().find("a"), "its copy went too");
    }

    /** Every preview of a favourite taken out goes, whatever it is (a PNG left beside a GIF, copied from another computer). */
    @Test
    void aFavouriteTakenOutLosesEveryPreviewOfIt() throws Exception {
        available.put("a", file("a.webp", "sticker"));
        available.put("b", file("b.webp", "other"));
        SavedMedia s = withPreviews();
        s.keep(Set.of("a", "b"));
        Files.writeString(temp.resolve("saved").resolve(SavedMedia.PREVIEWS).resolve("ha.png"), "older");
        s.keep(Set.of("b"));
        try (var left = Files.list(temp.resolve("saved").resolve(SavedMedia.PREVIEWS))) {
            assertEquals(List.of("hb.gif"), left.map(p -> String.valueOf(p.getFileName())).toList());
        }
    }

    /** The core gives a favourite's preview to the window, or says there's none (no file, never "no address"). */
    @Test
    @SuppressWarnings("NullAway") // no homeserver: what this checks never reaches it
    void theDownloaderGivesAFavouritesPreviewOrSaysThereIsNone() throws Exception {
        String url = "mxc://media-telegram.localhost/con-vista";
        Path dir = Files.createDirectories(app.unichat.settings.Settings.dataDir().resolve("media-library").resolve(SavedMedia.PREVIEWS));
        try (var io = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            MediaDownloader d = new MediaDownloader(null, io);
            var none = d.preview(url);
            var e = org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class, none::get);
            org.junit.jupiter.api.Assertions.assertInstanceOf(java.io.FileNotFoundException.class, e.getCause());
            Path p = Files.writeString(dir.resolve(app.unichat.support.Hashes.sha256(MediaDownloader.cacheKey(url, 0, 0)) + ".gif"), "x");
            try {
                assertEquals(p, d.preview(url).get());
            } finally {
                Files.delete(p);
            }
        }
    }
}

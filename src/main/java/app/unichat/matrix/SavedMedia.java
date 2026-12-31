package app.unichat.matrix;

import app.unichat.codec.StickerPreviews;
import app.unichat.support.Hashes;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The person's own copy of their favourite stickers and GIFs, in the data folder beside the list that names them: it travels
 * with them, and neither the cache's limit nor a bridge that lost the file can take a favourite away. A copy only goes when
 * it stops being a favourite: never when the list comes in empty at start, which may just be a damaged list. Each copy
 * also has a very small preview of what it is ({@link #preview}, {@code codec/StickerPreviews}) in {@code previews/},
 * so a favourite shows at once and is always known; it goes with its copy.
 */
final class SavedMedia {
    private static final int MAX_RETRIES = 5;

    private final Path dir;
    private final Function<String, CompletableFuture<Path>> fetch;
    private final Function<String, String> names;
    private final Executor io;
    private final long retrySeconds;
    private final BiFunction<Path, Path, @Nullable Path> previews;
    /** Where previews are made: a stranger's sticker can take its tools a minute, never on the thread that downloads chats' media. */
    private final Executor previewIo;
    /** The copies a preview was tried for in this run and none could be made of: not tried again at every keep. */
    private final Set<String> noPreview = ConcurrentHashMap.newKeySet();
    /** The previews being made now: two keeps close together never make one twice into one file. */
    private final Set<String> making = ConcurrentHashMap.newKeySet();
    private Set<String> wanted = Set.of();
    /** The favourites with their copy here, as last seen. */
    private final Set<String> have = ConcurrentHashMap.newKeySet();
    private volatile @Nullable Runnable heard;
    /** Its session ended: no keep, retry or copy from now on (a retry already due finds this and does nothing). */
    private volatile boolean stopped;

    SavedMedia(Path dir, Function<String, CompletableFuture<Path>> fetch, Function<String, String> names, Executor io, long retrySeconds) {
        this(dir, fetch, names, io, retrySeconds, StickerPreviews::make, PREVIEWER);
    }

    SavedMedia(Path dir, Function<String, CompletableFuture<Path>> fetch, Function<String, String> names, Executor io, long retrySeconds,
               BiFunction<Path, Path, @Nullable Path> previews, Executor previewIo) {
        this.dir = dir;
        this.fetch = fetch;
        this.names = names;
        this.io = io;
        this.retrySeconds = retrySeconds;
        this.previews = previews;
        this.previewIo = previewIo;
    }

    /**
     * Beside a copy that came from another computer ({@link FavouriteCopies#arrived}), this mark: its address is on that
     * computer's server, not on this one's, so it's sent as a copy ({@link #fromElsewhere}).
     */
    static final String ELSEWHERE = ".elsewhere";

    /** Whether {@code url}'s copy came from another computer: its address isn't this server's. */
    boolean fromElsewhere(String url) {
        return Files.exists(dir.resolve(names.apply(url) + ELSEWHERE));
    }

    /**
     * {@code files}, favourites' copies, came from another computer in one round: each is that favourite's copy from now
     * on, its preview made at once, and who hears the copies is told once ({@link #onCopies}). A file of no favourite here
     * does nothing.
     */
    void arrived(Set<String> files) {
        Set<String> bases = new HashSet<>();
        for (String f : files) {
            int dot = f.indexOf('.');
            bases.add(dot < 0 ? f : f.substring(0, dot)); // the name before its extension, as {@code support/CopyName}
        }
        boolean grew = false;
        for (String url : current()) {
            Path copy = bases.contains(names.apply(url)) ? find(url) : null;
            if (copy == null) continue;
            grew |= have.add(url);
            previewOf(url, copy);
        }
        if (grew) told();
    }

    /** Whether {@code url}'s favourite has its own copy, as last seen (no file read: windows ask it at each draw). */
    boolean hasCopy(String url) {
        return have.contains(url);
    }

    /** {@code r} hears each time favourites got their copy (saved here, found at start, or come from another computer). */
    void onCopies(Runnable r) {
        heard = r;
    }

    private void told() {
        Runnable r = heard;
        if (r != null) r.run();
    }

    /** The copy of {@code url}, or null. */
    @Nullable Path find(String url) {
        return MediaDownloader.findCached(dir, names.apply(url));
    }

    /** The very small preview of {@code url}'s copy (a GIF when it moves, a PNG when not), or null while there's none. */
    @Nullable Path preview(String url) {
        return MediaDownloader.findCached(previewDir(), names.apply(url));
    }

    private Path previewDir() {
        return dir.resolve(PREVIEWS);
    }

    /** Makes the favourites' previews, one at a time, beside the threads that download chats' media. */
    private static final Executor PREVIEWER = java.util.concurrent.Executors.newSingleThreadExecutor(
            app.unichat.support.Threads.daemon("favourite-previews"));

    /** The folder of the previews, inside the copies' (never a name a copy's search matches: those are hashes). */
    static final String PREVIEWS = "previews";

    /** The copies checked against their hash in this run: each file is read once, not at every keep. */
    private final Set<String> checked = ConcurrentHashMap.newKeySet();

    /**
     * The copy of {@code url} if it's still what was saved, by the hash kept beside it ({@link #HASH}); else null, and one
     * that no longer matches (cut short on disk, half there from a copy between computers) deleted, to be fetched again.
     * A copy from before hashes were kept is taken as it is, and checked from then on. On the work thread ({@link #io}).
     */
    private @Nullable Path intact(String url) {
        Path copy = find(url);
        if (copy == null || checked.contains(url)) return copy;
        Path hash = hashOf(url);
        try {
            String now = Hashes.sha256(Files.readAllBytes(copy));
            if (!Files.exists(hash)) {
                Files.writeString(hash, now);
            } else if (!now.equals(Files.readString(hash).strip())) {
                System.err.println("A favourite sticker's saved copy is no longer what was saved; fetching it again.");
                delete(url);
                return null;
            }
            checked.add(url);
            return copy;
        } catch (IOException e) {
            return copy; // unreadable now: kept, checked again at the next keep
        }
    }

    /** Beside each copy, the hash of what was saved ({@code <name>.sha256}; never taken for a copy by {@code findCached}). */
    static final String HASH = app.unichat.support.CopyName.SIDECAR;

    private Path hashOf(String url) {
        return dir.resolve(names.apply(url) + HASH);
    }

    /** These are the favourites from now on: copies what's new, deletes what stopped being one. */
    synchronized void keep(Collection<String> urls) {
        if (stopped) return;
        Set<String> now = Set.copyOf(new HashSet<>(urls));
        if (now.equals(wanted)) return;
        Set<String> gone = new HashSet<>(wanted);
        gone.removeAll(now);
        wanted = now;
        io.execute(() -> {
            gone.forEach(this::delete);
            var _ = copyMissing(now, 0);
        });
    }

    /**
     * At start the bridges may not be up yet: what couldn't be fetched is tried again later, and at the next start. Done
     * with how many are still without a copy.
     */
    CompletableFuture<Long> copyMissing(Set<String> urls, int retry) {
        List<CompletableFuture<Boolean>> copies = new ArrayList<>();
        boolean[] grew = {false};
        for (String url : urls) {
            Path copy = intact(url);
            if (copy == null) {
                copies.add(fetch.apply(url).handleAsync((file, err) -> err == null && copy(url, file), io));
            } else {
                grew[0] |= have.add(url);
                previewOf(url, copy);
            }
        }
        return CompletableFuture.allOf(copies.toArray(CompletableFuture[]::new)).thenApply(_ -> {
            if (grew[0] || copies.stream().anyMatch(CompletableFuture::join)) told(); // once a round: each tile drawn again once
            // by the copies there now: one that came from another computer meanwhile is saved, whatever its fetch did
            long failed = urls.stream().filter(u -> find(u) == null).count();
            if (failed == 0) return 0L;
            System.err.println("Favourite stickers without a saved copy yet: " + failed);
            if (!stopped && retry < MAX_RETRIES && urls.equals(current())) {
                CompletableFuture.delayedExecutor(retrySeconds, TimeUnit.SECONDS, io).execute(() -> {
                    if (!stopped) { var _ = copyMissing(urls, retry + 1); }
                });
            }
            return failed;
        });
    }

    /** Its session ended (signed out, quit): nothing is kept or tried again, so no fetch goes through a client that's gone. */
    void stop() {
        stopped = true;
    }

    /** Whether {@link #stop} was called. */
    boolean stopped() {
        return stopped;
    }

    private synchronized Set<String> current() {
        return wanted;
    }

    private boolean copy(String url, Path file) {
        String name = PathParts.name(file);
        int dot = name.lastIndexOf('.');
        Path tmp = dir.resolve(names.apply(url) + ".download");
        try {
            Files.createDirectories(dir);
            Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.writeString(hashOf(url), Hashes.sha256(Files.readAllBytes(tmp)));
            Path copy = dir.resolve(names.apply(url) + (dot < 0 ? "" : name.substring(dot)));
            Files.move(tmp, copy, StandardCopyOption.REPLACE_EXISTING);
            checked.add(url);
            have.add(url);
            previewOf(url, copy);
            return true;
        } catch (IOException e) {
            System.err.println("Could not save a copy of a favourite sticker: " + e.getMessage());
            return false;
        }
    }

    /**
     * Has {@code copy}'s preview made ({@link #previewIo}) unless it has one, one is being made, or none could be made of it
     * in this run. One taken out of the favourites meanwhile goes, preview and all, once it's made.
     */
    private void previewOf(String url, Path copy) {
        if (noPreview.contains(url) || preview(url) != null || !making.add(url)) return;
        previewIo.execute(() -> {
            try {
                Files.createDirectories(previewDir());
                if (previews.apply(copy, previewDir().resolve(names.apply(url))) == null) noPreview.add(url);
            } catch (IOException e) {
                System.err.println("Could not make the folder of the favourites' previews: " + e.getMessage());
            } finally {
                making.remove(url);
                if (!current().contains(url)) delete(url);
            }
        });
    }

    /**
     * Deletes {@code url}'s copy, its hash and every preview of it. A preview being made meanwhile is deleted when it's
     * made ({@link #previewOf}), with the copy again if its maker held it open (Windows).
     */
    private void delete(String url) {
        Path copy = MediaDownloader.findCached(dir, names.apply(url));
        checked.remove(url);
        have.remove(url);
        noPreview.remove(url);
        try {
            if (Files.isDirectory(previewDir())) {
                try (var all = Files.newDirectoryStream(previewDir(), names.apply(url) + "*")) {
                    for (Path p : all) Files.deleteIfExists(p);
                }
            }
            Files.deleteIfExists(hashOf(url));
            Files.deleteIfExists(dir.resolve(names.apply(url) + ELSEWHERE));
            if (copy != null) Files.deleteIfExists(copy);
        } catch (IOException e) {
            System.err.println("Could not delete the copy of a sticker: " + e.getMessage());
        }
    }
}

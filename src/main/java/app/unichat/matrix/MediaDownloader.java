package app.unichat.matrix;

import app.unichat.links.LinkInspector;
import app.unichat.model.LinkMedia;
import app.unichat.bridge.BridgePorts;
import app.unichat.settings.Settings;
import app.unichat.support.Hashes;
import app.unichat.model.MimeTypes;
import app.unichat.model.Mxc;
import app.unichat.support.I18n;
import app.unichat.support.LighterPictures;
import app.unichat.support.PathParts;
import app.unichat.support.Urls;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/**
 * Downloads media on demand into {@code cache/media} and keeps that folder under its limit ({@link MediaCache}); stickers
 * into {@code cache/sticker-cache}, with limits of their own (Ajustes → Privacidad), so photos and videos never push them
 * out; favourites have their own copy ({@link SavedMedia}).
 */
final class MediaDownloader {
    private final MatrixClient client;
    private final LinkInspector links = new LinkInspector();
    private final ExecutorService io;
    private final Map<String, CompletableFuture<Path>> mediaInFlight = new ConcurrentHashMap<>();
    /** Addresses answered "not there" a while ago: not asked again on every redraw for some hours ({@link GoneMedia}). */
    private final GoneMedia notThere = new GoneMedia();
    /** When each folder was last trimmed. */
    private final Map<String, java.util.concurrent.atomic.AtomicLong> lastTrim = new ConcurrentHashMap<>();
    private static final String MEDIA = "media";
    private static final String STICKERS = "sticker-cache";

    private volatile Set<String> pinned = Set.of();
    private final SavedMedia saved;
    /** Who hears that favourites got their copy ({@code service.KeptCopies}). */
    private final java.util.List<Runnable> copiesHeard = new java.util.concurrent.CopyOnWriteArrayList<>();

    MediaDownloader(MatrixClient client, ExecutorService io) {
        this.client = client;
        this.io = io;
        saved = new SavedMedia(FavouriteCopies.folder(), url -> media(url, 0, 0), FavouriteCopies::name, io, 60);
        saved.onCopies(() -> copiesHeard.forEach(Runnable::run));
    }

    /**
     * The {@code file:} addresses this computer may open: only files we sent (their local echo). A message's address is
     * its sender's to choose, so any other {@code file:} one, a file of this computer or a share on another, is refused.
     */
    private final Set<String> ownFiles = ConcurrentHashMap.newKeySet();

    /** {@code file} is one we are sending: its message shows it from disk until the server has it. */
    void ownFile(Path file) {
        ownFiles.add(file.toUri().toString());
    }

    /** What I uploaded this session, by its server address: played from disk, not downloaded back, while it's unchanged. */
    private final Map<String, Sent> uploaded = new ConcurrentHashMap<>();

    /** A file as it was sent: edited since (another size or time), it's no longer what the message holds. */
    private record Sent(Path file, long size, java.nio.file.attribute.FileTime modified) {
        static Sent of(Path file) throws IOException {
            return new Sent(file, Files.size(file), Files.getLastModifiedTime(file));
        }

        boolean unchanged() {
            try {
                return equals(of(file));
            } catch (IOException e) {
                return false;
            }
        }
    }

    /** {@code file} is on the server at {@code mxc} now: its message will have that address once its event comes. */
    void uploaded(String mxc, Path file) {
        if (mxc == null) return;
        try {
            uploaded.put(mxc, Sent.of(file));
        } catch (IOException e) {
            // Gone already: it downloads like any other.
        }
    }

    /** Who wants to know how far each download in flight got, by its cache key. */
    private final Map<String, java.util.List<java.util.function.DoubleConsumer>> watching = new ConcurrentHashMap<>();

    /** How many downloads someone watches (for tests). */
    int watched() { return watching.size(); }

    /** {@link #media(String, int, int)}, telling {@code progress} how much has arrived while it downloads. */
    CompletableFuture<Path> media(@Nullable String url, int width, int height, java.util.function.DoubleConsumer progress) {
        return watched(key(MEDIA, url, width, height), progress, () -> media(url, width, height));
    }

    /** A sticker's original, in the stickers' own folder, telling {@code progress} how much has arrived. */
    CompletableFuture<Path> sticker(@Nullable String url, java.util.function.DoubleConsumer progress) {
        return watched(key(STICKERS, url, 0, 0), progress, () -> fetch(url, 0, 0, STICKERS));
    }

    private CompletableFuture<Path> watched(String key, java.util.function.DoubleConsumer progress,
                                            java.util.function.Supplier<CompletableFuture<Path>> start) {
        watching.computeIfAbsent(key, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(progress);
        // The key goes with its last watcher, before whoever waits hears the download is over.
        return start.get().whenComplete((p, e) -> watching.computeIfPresent(key, (k, l) -> {
            l.remove(progress);
            return l.isEmpty() ? null : l;
        }));
    }

    /** A download's key in flight: the media folder's as it always was, another folder's apart. */
    private static String key(String folder, @Nullable String url, int width, int height) {
        String k = cacheKey(url, width, height);
        return folder.equals(MEDIA) ? k : folder + ":" + k;
    }

    /** The local file of {@code url}: from the cache, or downloaded once however many ask at the same time. */
    CompletableFuture<Path> media(@Nullable String url, int width, int height) {
        return fetch(url, width, height, MEDIA);
    }

    private CompletableFuture<Path> fetch(@Nullable String url, int width, int height, String folder) {
        if (url == null || url.isBlank()) return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("error.noUrl")));
        if (url.startsWith("file:")) {
            return ownFiles.contains(url) ? CompletableFuture.completedFuture(Path.of(URI.create(url)))
                    : CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("error.noUrl")));
        }
        Sent sent = uploaded.get(url);
        if (sent != null && sent.unchanged()) return CompletableFuture.completedFuture(sent.file());
        Path own = saved.find(url);
        if (own != null) return CompletableFuture.completedFuture(own);
        MatrixException answered = notThere.answer(url);
        if (answered != null) return CompletableFuture.failedFuture(answered);
        String key = key(folder, url, width, height);
        Path dir = Settings.get().cacheDir().resolve(folder);
        String hash = Hashes.sha256(cacheKey(url, width, height));
        Path cached = findCached(dir, hash);
        if (cached == null && folder.equals(STICKERS)) cached = adopt(hash, dir);
        if (cached != null) {
            MediaCache.touch(cached);
            return CompletableFuture.completedFuture(cached);
        }
        CompletableFuture<Path> f = new CompletableFuture<>();
        CompletableFuture<Path> prev = mediaInFlight.putIfAbsent(key, f);
        if (prev != null) return prev;
        io.execute(() -> {
            // Out of the in-flight map before it's told: one asked once it's done asks again, never gets this one back.
            try {
                Path got = download(url, width, height, dir, hash, done -> {
                    var l = watching.get(key);
                    if (l != null) l.forEach(c -> c.accept(done));
                });
                mediaInFlight.remove(key, f);
                f.complete(got);
                trim(folder, dir);
            } catch (Throwable t) {
                notThere.heard(url, t);
                if (told.add(key)) {
                    if (told.size() > MAX_TOLD) told.clear();
                    System.err.println(failure(url, t));
                }
                mediaInFlight.remove(key, f);
                f.completeExceptionally(t);
            }
        });
        return f;
    }

    /** Downloads whose failure was logged this run: once each (an expired avatar is asked for on every look). */
    private final Set<String> told = ConcurrentHashMap.newKeySet();
    private static final int MAX_TOLD = 1000;

    /**
     * What's logged of a download that failed: where it came from (a bridge's direct media, the server, the web) and
     * what that answered (status, errcode) or what went wrong; never the address, which a stranger's message gave. Two
     * WhatsApp GIFs never came on the person's Windows PC (2026-12-30) with nothing logged to tell why: WhatsApp's bridge
     * fetches its direct media from WhatsApp when asked, and asks the phone again for one gone from WhatsApp's servers.
     */
    static String failure(@Nullable String url, Throwable error) {
        Throwable e = app.unichat.support.Errors.unwrap(error);
        Mxc mxc = Mxc.parse(url);
        String bridge = mxc == null ? null : BridgePorts.directMediaBridge(mxc.server());
        String from = bridge != null ? bridge + "'s direct media" : mxc != null ? "the server" : "a web address";
        String what = e instanceof MatrixException m && m.status() != 0
                ? m.status() + (m.errcode() == null ? "" : " " + m.errcode())
                : e.getClass().getSimpleName();
        return "Media not downloaded (" + from + "): " + what;
    }

    /** A sticker the media folder holds from before it had its own: moved into the stickers' folder, not downloaded again. */
    private @Nullable Path adopt(String hash, Path stickers) {
        Path old = findCached(Settings.get().cacheDir().resolve(MEDIA), hash);
        if (old == null) return null;
        try {
            Files.createDirectories(stickers);
            return Files.move(old, stickers.resolve(old.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            return old;
        }
    }

    /**
     * Whether {@code error} from {@link #media} means the file will never come: the server or the bridge says it's not
     * there (404, 410: deleted, expired) or refuses what was asked (400, 413), or the address isn't one it opens (our own
     * refusals carry no status nor cause). A dropped connection, a 5xx or a 429 may work next time.
     */
    static boolean gone(Throwable error) {
        Throwable e = error;
        while (e instanceof java.util.concurrent.CompletionException || e instanceof java.util.concurrent.ExecutionException) {
            if (e.getCause() == null) break;
            e = e.getCause();
        }
        if (!(e instanceof MatrixException m)) return false;
        if ("M_NOT_FOUND".equals(m.errcode()) || "M_TOO_LARGE".equals(m.errcode())) return true;
        return switch (m.status()) {
            case 400, 404, 410, 413 -> true;
            case 0 -> m.getCause() == null;
            default -> false;
        };
    }

    CompletableFuture<java.util.Optional<LinkMedia>> linkMedia(String url) {
        if (!Settings.get().linkPreviews()) return CompletableFuture.completedFuture(java.util.Optional.empty());
        return links.inspect(url);
    }

    CompletableFuture<java.util.Optional<app.unichat.model.LinkPreview>> linkPreview(String url) {
        if (!Settings.get().linkPreviews()) return CompletableFuture.completedFuture(java.util.Optional.empty());
        return links.preview(url);
    }

    /** Pinned in the cache from now on: {@link MediaCache}. */
    void keep(java.util.Collection<String> urls) {
        pinned = urls.stream().map(u -> Hashes.sha256(cacheKey(u, 0, 0))).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** Its session ended: the favourites' copies are kept and tried again no more ({@link SavedMedia#stop}). */
    void stop() {
        saved.stop();
    }

    /** Whether {@link #stop} was called. */
    boolean stopped() {
        return saved.stopped();
    }

    /** The favourites from now on, each with its own copy. */
    void save(java.util.Collection<String> urls) {
        saved.keep(urls);
    }

    /** Whether {@code url}'s favourite has its own copy ({@link SavedMedia#hasCopy}). */
    boolean hasCopy(String url) {
        return saved.hasCopy(url);
    }

    /** {@code files}, favourites' copies, came from another computer ({@link SavedMedia#arrived}). */
    void copiesArrived(Set<String> files) {
        saved.arrived(files);
    }

    /** {@code r} hears each time favourites got their copy ({@link SavedMedia#onCopies}). */
    void addCopiesListener(Runnable r) {
        copiesHeard.add(r);
    }

    void removeCopiesListener(Runnable r) {
        copiesHeard.remove(r);
    }

    /** Whether {@code url}'s saved copy came from another computer ({@link SavedMedia#fromElsewhere}). */
    boolean fromElsewhere(String url) {
        return saved.fromElsewhere(url);
    }

    /** The very small preview of a favourite's copy ({@link SavedMedia#preview}); failed while there's none. */
    CompletableFuture<Path> preview(String url) {
        Path p = saved.preview(url);
        return p != null ? CompletableFuture.completedFuture(p) : CompletableFuture.failedFuture(new java.io.FileNotFoundException("no preview yet"));
    }

    /**
     * A bridge's direct media and web addresses only come as the original, whatever the size asked: one file for all of them.
     * Each size used to be a whole copy (a GIF of several MB, twice or more).
     */
    static String cacheKey(@Nullable String url, int width, int height) {
        Mxc mxc = Mxc.parse(url);
        boolean scalable = mxc != null && BridgePorts.directMediaBase(mxc.server()) == null;
        return url + "|" + (scalable ? Math.max(0, width) + "x" + Math.max(0, height) : "0x0");
    }

    /** At most once a minute per folder: listing thousands of files after every thumbnail would cost more than it saves. */
    private void trim(String folder, Path dir) {
        var at = lastTrim.computeIfAbsent(folder, f -> new java.util.concurrent.atomic.AtomicLong());
        long now = System.currentTimeMillis();
        long last = at.get();
        if (now - last < 60_000 || !at.compareAndSet(last, now)) return;
        Settings s = Settings.get();
        if (folder.equals(STICKERS)) {
            MediaCache.trimOldest(dir, s.stickerCacheMb() * 1024L * 1024L, s.stickerCacheCount(), pinned);
        } else {
            MediaCache.trim(dir, s.mediaCacheMb() * 1024L * 1024L, pinned);
        }
    }

    private Path download(String url, int w, int h, Path dir, String hash, java.util.function.@Nullable DoubleConsumer progress)
            throws IOException {
        Path tmp = dir.resolve(hash + ".download");
        Files.deleteIfExists(tmp);
        @Nullable String contentType;
        boolean thumbnail = false; // the server's /thumbnail answered: the only download worth making lighter
        if (url.startsWith(Mxc.SCHEME)) {
            Mxc mxc = Mxc.parse(url);
            if (mxc == null) throw new MatrixException(0, null, I18n.t("media.badUrl"));
            String sm = Urls.enc(mxc.server()) + "/" + Urls.enc(mxc.mediaId());
            contentType = null;
            String bridge = BridgePorts.directMediaBase(mxc.server());
            if (bridge != null) {
                // Direct media: the bridge fetches it from the network now (nothing was copied to the server).
                contentType = client.download(bridge + "/_matrix/client/v1/media/download/" + sm, false, tmp, progress);
            } else if (w > 0 && h > 0) {
                String q = "?width=" + w + "&height=" + h + "&method=scale";
                try {
                    contentType = fetchMedia("/thumbnail/" + sm + q, tmp, null);
                    thumbnail = true;
                } catch (MatrixException e) {
                    contentType = null; // not thumbnailable: fall back to the original
                }
            }
            if (contentType == null && !Files.exists(tmp)) contentType = fetchMedia("/download/" + sm, tmp, progress);
        } else if (url.startsWith("http://") || url.startsWith("https://")) {
            // Web addresses come from messages: never to this machine or its network.
            contentType = links.download(url, tmp);
        } else {
            throw new MatrixException(0, null, I18n.t("media.unsupportedUrl"));
        }
        // Lightened before it has its final name: a cached name only ever points at the file that stays.
        if (thumbnail) {
            Path lighter = LighterPictures.lighter(tmp);
            if (!lighter.equals(tmp)) return lighter;
        }
        Path target = dir.resolve(hash + extension(contentType));
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    /** Authenticated media (Matrix 1.11) with fallback to the legacy unauthenticated endpoints. */
    private @Nullable String fetchMedia(String suffix, Path tmp, java.util.function.@Nullable DoubleConsumer progress)
            throws IOException {
        try {
            return client.download("/_matrix/client/v1/media" + suffix, true, tmp, progress);
        } catch (MatrixException e) {
            if (!e.isUnrecognized()) throw e;
            return client.download("/_matrix/media/v3" + suffix, true, tmp, progress);
        }
    }

    static @Nullable Path findCached(Path dir, String hash) {
        if (!Files.isDirectory(dir)) return null;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, hash + "*")) {
            for (Path p : ds) {
                String n = PathParts.name(p);
                if (!n.endsWith(".download") && !n.contains(".part") && !n.endsWith(SavedMedia.HASH) && !n.endsWith(SavedMedia.ELSEWHERE)) return p;
            }
        } catch (IOException ignored) {
            // treat as not cached
        }
        return null;
    }

    static String extension(@Nullable String contentType) {
        String ext = MimeTypes.extension(contentType);
        // JavaFX refuses a ".mov" by its name, but plays the same file as ".mp4".
        return ext.equals(".mov") ? ".mp4" : ext;
    }
}

package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Downloads of pinned files: {@code target} only appears, whole, if the checksum matches. */
public final class Downloads {

    private Downloads() {}

    /** See {@link #fetch(String, long, String, Path, String, DoubleConsumer, Consumer)}. */
    public static void fetch(String url, long size, String sha256, Path target, String what, DoubleConsumer progress)
            throws IOException, InterruptedException {
        fetch(url, size, sha256, target, what, progress, part -> { });
    }

    /**
     * Blocking.
     *
     * @param size       in bytes; 0 when unknown, and {@code progress} isn't told
     * @param what       for error messages, already in the language in use ({@code I18n.t("download.what.voiceModel")})
     * @param progress   gets 0..1
     * @param beforeMove gets the whole, checked file just before it takes {@code target}'s name
     */
    public static void fetch(String url, long size, String sha256, Path target, String what, DoubleConsumer progress,
                             Consumer<Path> beforeMove) throws IOException, InterruptedException {
        fetch(url, size, sha256, target, what, progress, beforeMove, STALL);
    }

    /** No byte for this long and a download gives up: a stalled one held the local server's lock for good. */
    static final Duration STALL = StalledBody.QUIET;

    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "the downloaded file's SHA-256 against the one pinned in the app: both public, nothing secret to find by timing")
    static void fetch(String url, long size, String sha256, Path target, String what, DoubleConsumer progress,
                      Consumer<Path> beforeMove, Duration stall) throws IOException, InterruptedException {
        // The request's timeout bounds the wait for the headers; StalledBody, each wait for the body.
        StalledBody.Watch watch = StalledBody.watch(stall);
        HttpResponse<InputStream> res;
        try {
            res = HttpClients.Kind.WEB.client().send(HttpRequest.newBuilder(URI.create(url)).timeout(STALL).build(),
                    watch.of(HttpResponse.BodyHandlers.ofInputStream()));
        } catch (IOException e) {
            if (watch.stalled()) throw new IOException(I18n.t("download.stalled", what), e); // before the answer was handed back
            throw e;
        }
        if (res.statusCode() != 200) {
            res.body().close(); // left open, the connection stayed busy with a body nobody reads
            throw new IOException(I18n.t("download.http", res.statusCode(), what));
        }
        MessageDigest md = sha256();
        try (InputStream in = new DigestInputStream(res.body(), md)) {
            SafeFile.at(target, ".part").beforeMove(part -> {
                if (!HexFormat.of().formatHex(md.digest()).equals(sha256)) throw new IOException(I18n.t("download.corrupt", what));
                beforeMove.accept(part);
            }).write(out -> copy(in, out, size, what, done -> {
                if (size > 0) progress.accept(Math.min(1, (double) done / size));
            }));
        }
    }

    /** Copies {@code in} to {@code out}, at most {@code size} bytes when known; a body that stopped arriving says so. */
    private static void copy(InputStream in, java.io.OutputStream out, long size, String what, java.util.function.LongConsumer done)
            throws IOException {
        byte[] buf = new byte[1 << 16];
        long total = 0;
        int n;
        while ((n = read(in, buf, what)) > 0) {
            out.write(buf, 0, n);
            total += n;
            // A pinned file's size is exact: a server sending more fills the disk before the hash could say so.
            if (size > 0 && total > size) throw new IOException(I18n.t("download.corrupt", what));
            done.accept(total);
        }
    }

    /** {@code in.read(buf)}, a body that stopped arriving said as {@code download.stalled}. */
    private static int read(InputStream in, byte[] buf, String what) throws IOException {
        try {
            return in.read(buf);
        } catch (IOException e) {
            if (StalledBody.stalled(e)) throw new IOException(I18n.t("download.stalled", what), e);
            throw e;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

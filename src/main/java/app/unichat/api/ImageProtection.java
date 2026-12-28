package app.unichat.api;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;

/** Protecting a picture from AI training before sending it: one at a time for the whole app. */
@CoreOnly
public interface ImageProtection {
    /** Never protects: until the app sets the real one, and in tests. */
    ImageProtection NONE = new ImageProtection() {
        @Override public Protection status() { return Protection.IDLE; }
        @Override public void addListener(Runnable l) { /* never changes */ }
        @Override public void removeListener(Runnable l) { /* never changes */ }
        @Override public CompletableFuture<@Nullable Path> start(Path in, Path out, ProtectionLevel level) {
            return CompletableFuture.completedFuture(null);
        }
        @Override public void cancel() { /* nothing going */ }
        @Override public void dismiss() { /* nothing shown */ }
        @Override public boolean canInstall() { return false; }
        @Override public boolean installed() { return false; }
        @Override public long downloadMb() { return 0; }
    };

    Protection status();

    /** Hears every change of {@link #status()}, on any thread. */
    void addListener(Runnable l);

    void removeListener(Runnable l);

    /**
     * Starts protecting {@code in} into {@code out}: {@code out} once it's written; failed at once ({@code cloak.busy})
     * while another is going, and null when it's cancelled or fails ({@link #status()} says why). It always ends: whoever waits lets go.
     */
    CompletableFuture<@Nullable Path> start(Path in, Path out, ProtectionLevel level);

    /** Stops what's going; the bar then goes away. */
    void cancel();

    /** Takes a finished, failed or cancelled job off the bar. */
    void dismiss();

    /** Whether this computer can install the tool at all. */
    boolean canInstall();

    /** Whether the tool is already installed (no download first). */
    boolean installed();

    /** How much the first use downloads, in MB. */
    long downloadMb();
}

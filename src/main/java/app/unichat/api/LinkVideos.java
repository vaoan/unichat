package app.unichat.api;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** The video a link leads to (a reel shown as a picture), downloaded to play here. */
@FunctionalInterface
public interface LinkVideos {
    /** Downloads nothing: until the app sets the real one, and in tests. */
    LinkVideos NONE = url -> CompletableFuture.failedFuture(new IOException("nothing to download it"));

    CompletableFuture<Path> of(String url);
}

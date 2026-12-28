package app.unichat.api;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** The passkey probe (asked for with a flag): a page that tells what this browser's passkeys can do, written down. */
@CoreOnly
public interface PasskeyProbing {
    /** Whether the person asked for it. */
    boolean asked();

    /** Where its findings are written. */
    Path file();

    /** Opens the page; {@code told} hears each finding, said for the person, once it's written down. */
    CompletableFuture<Void> run(Consumer<URI> browser, Consumer<String> told);

    PasskeyProbing NONE = new PasskeyProbing() {
        @Override public boolean asked() { return false; }
        @Override public Path file() { return Path.of(""); }
        @Override public CompletableFuture<Void> run(Consumer<URI> browser, Consumer<String> told) {
            return CompletableFuture.failedFuture(new IOException("no probe"));
        }
    };
}

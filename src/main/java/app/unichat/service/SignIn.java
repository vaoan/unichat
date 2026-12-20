package app.unichat.service;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Signing in from the first screen: to the person's own Matrix server, or to the one Unichat runs on this computer. */
public interface SignIn {
    /** Whether this computer can run Unichat's own server (the recommended way); its button shows only then. */
    boolean localAvailable();

    /** Signs in to the person's own server; fails with what went wrong. */
    CompletableFuture<ChatService> login(String server, String user, String password);

    /**
     * Installs and starts the server on this computer if needed, then signs in to it; blocking, off the UI thread.
     * @param progress what it's doing now, in the person's words
     */
    ChatService useLocal(Consumer<String> progress) throws IOException, InterruptedException;
}

package app.unichat;

import app.unichat.api.Welcome;
import app.unichat.service.ChatService;
import app.unichat.matrix.MatrixLogin;
import app.unichat.server.LocalServer;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The core's {@link Welcome}, the one way to sign in: over Matrix, to the local server or to the demo; it hands
 * the service made to whoever runs sessions ({@code began}); told when that session signed out ({@link #ended}). One
 * session at a time: a sign-in while one runs is refused.
 */
final class CoreWelcome implements Welcome {
    private final Consumer<ChatService> began;
    private volatile boolean signedIn;
    private volatile @Nullable Runnable signedInHeard;
    private volatile @Nullable Runnable signedOutHeard;

    /** @param began runs each session signed in to (the core serves its roles) */
    CoreWelcome(Consumer<ChatService> began) {
        this.began = began;
    }

    @Override public boolean signedIn() { return signedIn; }

    @Override public boolean localAvailable() { return LocalServer.get() != null; }

    @Override
    public CompletableFuture<Started> login(String server, String user, String password) {
        if (signedIn) return already();
        return MatrixLogin.login(server, user, password).thenApply(this::began);
    }

    @Override
    public CompletableFuture<Started> useLocal(Consumer<String> progress) {
        if (signedIn) return already();
        CompletableFuture<Started> done = new CompletableFuture<>();
        Thread.ofVirtual().name("sign-in-local").start(() -> {
            try {
                done.complete(began(local(progress)));
            } catch (IOException | RuntimeException e) {
                done.completeExceptionally(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                done.completeExceptionally(e);
            }
        });
        return done;
    }

    @Override
    public CompletableFuture<Started> demo() {
        if (signedIn) return already();
        Settings.get().setBackend("demo");
        return CompletableFuture.completedFuture(began(SessionCore.demo()));
    }

    @Override public void onSignedIn(@Nullable Runnable l) { signedInHeard = l; }

    @Override public void onSignedOut(@Nullable Runnable l) { signedOutHeard = l; }

    /** A session saved was run: signed in, as if just now. */
    Started began(ChatService svc) {
        signedIn = true;
        began.accept(svc);
        Runnable l = signedInHeard;
        if (l != null) l.run();
        return new Started(true);
    }

    /** The session signed out: the core waits for the next sign-in. */
    void ended() {
        signedIn = false;
        Runnable l = signedOutHeard;
        if (l != null) l.run();
    }

    /** Installs and starts the server on this computer if needed, then signs in to it; blocking. */
    private static ChatService local(Consumer<String> progress) throws IOException, InterruptedException {
        LocalServer local = java.util.Objects.requireNonNull(LocalServer.get(), "offered only with a local server");
        local.ensureRunning(progress);
        String[] cred = local.credentials();
        progress.accept(I18n.t("login.signingIn"));
        ChatService svc = MatrixLogin.login(LocalServer.URL, cred[0], cred[1]).join(); // its failure ends useLocal's future
        Settings.get().setLocalServer(true);
        return svc;
    }

    private static CompletableFuture<Started> already() {
        return CompletableFuture.failedFuture(new IllegalStateException("Signed in already"));
    }
}

package app.unichat;

import app.unichat.api.Welcome;
import app.unichat.service.ChatService;
import app.unichat.settings.Settings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The core's {@link Welcome}: signs in over Matrix, to the local server or to the demo ({@link SignInFlow}), and hands
 * the service made to whoever runs sessions ({@code began}); told when that session signed out ({@link #ended}). One
 * session at a time: a sign-in while one runs is refused.
 */
final class CoreWelcome implements Welcome {
    private final Consumer<ChatService> began;
    private final SignInFlow flow = new SignInFlow();
    private volatile boolean signedIn;
    private volatile @Nullable Runnable signedInHeard;
    private volatile @Nullable Runnable signedOutHeard;

    /** @param began runs each session signed in to (the core serves its roles) */
    CoreWelcome(Consumer<ChatService> began) {
        this.began = began;
    }

    @Override public boolean signedIn() { return signedIn; }

    @Override public boolean localAvailable() { return flow.localAvailable(); }

    @Override
    public CompletableFuture<Started> login(String server, String user, String password) {
        if (signedIn) return already();
        return flow.login(server, user, password).thenApply(this::began);
    }

    @Override
    public CompletableFuture<Started> useLocal(Consumer<String> progress) {
        if (signedIn) return already();
        CompletableFuture<Started> done = new CompletableFuture<>();
        Thread.ofVirtual().name("sign-in-local").start(() -> {
            try {
                done.complete(began(flow.useLocal(progress)));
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

    private static CompletableFuture<Started> already() {
        return CompletableFuture.failedFuture(new IllegalStateException("Signed in already"));
    }
}

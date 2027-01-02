package app.unichat;

import app.unichat.api.Welcome;
import app.unichat.service.ChatService;
import app.unichat.matrix.MatrixLogin;
import app.unichat.server.LocalServer;
import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Said;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The core's {@link Welcome}, the one way to sign in: over Matrix, to the local server or to the demo; it hands
 * the service made to whoever runs sessions ({@code began}); told when that session signed out ({@link #ended}). One
 * session at a time: a sign-in while one runs, or while another is on its way (two windows at once), is refused.
 */
final class CoreWelcome implements Welcome {
    private final Consumer<ChatService> began;
    /** Ends the whole Unichat: its owner's quit. */
    private final Runnable quit;
    /** Told which window asked to quit (its going and the others', in the log). */
    private final Consumer<String> quitAskedBy;
    private volatile boolean signedIn;
    /** A sign-in on its way (the local server installing, Matrix answering): another meanwhile would start a second session. */
    private final java.util.concurrent.atomic.AtomicBoolean signingIn = new java.util.concurrent.atomic.AtomicBoolean();
    /** Each window's listeners, by its id ("" for the app in one program): every window hears every sign-in. */
    private final java.util.Map<String, Runnable> signedInHeard = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Runnable> signedOutHeard = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * @param quitAskedBy told the window that asked to quit, before the end ({@code WindowStates.quitAskedBy})
     * @param began runs each session signed in to (the core serves its roles)
     * @param quit ends the whole Unichat, when a window asks ({@link #quit})
     */
    CoreWelcome(Consumer<String> quitAskedBy, Consumer<ChatService> began, Runnable quit) {
        this.quitAskedBy = quitAskedBy;
        this.began = began;
        this.quit = quit;
    }

    @Override public boolean signedIn() { return signedIn; }

    @Override public boolean localAvailable() { return LocalServer.get() != null; }

    @Override
    public CompletableFuture<Started> login(String server, String user, String password) {
        if (server.isBlank() || user.isBlank() || password.isBlank()) {
            return CompletableFuture.failedFuture(new Said(I18n.t("login.fillAll")));
        }
        if (!starting()) return already();
        return ending(MatrixLogin.login(server.strip(), user.strip(), password).thenApply(this::began));
    }

    @Override
    public CompletableFuture<Started> useLocal(Consumer<String> progress) {
        if (!starting()) return already();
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
        return ending(done);
    }

    @Override
    public CompletableFuture<Started> demo() {
        if (!starting()) return already();
        try {
            Settings.get().setBackend("demo");
            return CompletableFuture.completedFuture(began(SessionCore.demo()));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(said(e));
        } finally {
            signingIn.set(false);
        }
    }

    @Override public void onSignedIn(@Nullable Runnable l) { hear(signedInHeard, "", l); }

    @Override public void onSignedOut(@Nullable Runnable l) { hear(signedOutHeard, "", l); }

    @Override public void quit() { quit.run(); }

    @Override public String helpAddress() { return I18n.t("login.help.address"); }

    private static void hear(java.util.Map<String, Runnable> heard, String window, @Nullable Runnable l) {
        if (l == null) heard.remove(window);
        else heard.put(window, l);
    }

    /** The same welcome as {@code window} sees it: its listeners are its own, beside every other window's. */
    Welcome forWindow(String window) {
        CoreWelcome all = this;
        return new Welcome() {
            @Override public boolean signedIn() { return all.signedIn(); }
            @Override public boolean localAvailable() { return all.localAvailable(); }
            @Override public CompletableFuture<Started> login(String server, String user, String password) { return all.login(server, user, password); }
            @Override public CompletableFuture<Started> useLocal(Consumer<String> progress) { return all.useLocal(progress); }
            @Override public CompletableFuture<Started> demo() { return all.demo(); }
            @Override public void onSignedIn(@Nullable Runnable l) { hear(signedInHeard, window, l); }
            @Override public void onSignedOut(@Nullable Runnable l) { hear(signedOutHeard, window, l); }
            @Override public void quit() {
                quitAskedBy.accept(window); // why each window goes, in the log
                all.quit();
            }
            @Override public String helpAddress() { return all.helpAddress(); }
        };
    }

    /** A session saved was run: signed in, as if just now. */
    Started began(ChatService svc) {
        signedIn = true;
        began.accept(svc);
        signedInHeard.values().forEach(Runnable::run);
        return new Started(true);
    }

    /** The session signed out: the core waits for the next sign-in. */
    void ended() {
        signedIn = false;
        signedOutHeard.values().forEach(Runnable::run);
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

    /** Whether a sign-in may start now: none runs and none is on its way; it's on its way from here. */
    private boolean starting() {
        if (signedIn || !signingIn.compareAndSet(false, true)) return false;
        if (!signedIn) return true;
        signingIn.set(false); // signed in between the two looks
        return false;
    }

    /** {@code attempt}, after which another sign-in may start (signed in by then, or failed). */
    private CompletableFuture<Started> ending(CompletableFuture<Started> attempt) {
        CompletableFuture<Started> out = new CompletableFuture<>();
        var _ = attempt.whenComplete((r, e) -> {
            signingIn.set(false);
            if (e == null) out.complete(r);
            else out.completeExceptionally(said(e));
        });
        return out;
    }

    /** {@code e} in the person's words, the same for every window: what the first screen shows of a failed sign-in. */
    private static Said said(Throwable e) {
        Throwable real = Errors.unwrap(e);
        return real instanceof Said s ? s : new Said(Errors.shown(real), real);
    }

    private static CompletableFuture<Started> already() {
        return CompletableFuture.failedFuture(new IllegalStateException("Signed in already"));
    }
}

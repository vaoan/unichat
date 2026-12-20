package app.unichat;

import app.unichat.matrix.MatrixLogin;
import app.unichat.server.LocalServer;
import app.unichat.service.ChatService;
import app.unichat.service.SignIn;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** The first screen's sign-in over Matrix and the local server: the one place that names both (signing in creates the service). */
final class SignInFlow implements SignIn {
    @Override
    public boolean localAvailable() { return LocalServer.get() != null; }

    @Override
    public CompletableFuture<ChatService> login(String server, String user, String password) {
        return MatrixLogin.login(server, user, password).thenApply(s -> s);
    }

    @Override
    public ChatService useLocal(Consumer<String> progress) throws IOException, InterruptedException {
        LocalServer local = Objects.requireNonNull(LocalServer.get(), "the button shows only with a local server");
        local.ensureRunning(progress);
        String[] cred = local.credentials();
        progress.accept(I18n.t("login.signingIn"));
        ChatService svc = MatrixLogin.login(LocalServer.URL, cred[0], cred[1]).join();
        Settings.get().setLocalServer(true);
        return svc;
    }
}

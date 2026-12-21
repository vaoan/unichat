package app.unichat.cloud;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** The account as the window reaches it ({@link CloudAccounts}): {@link CloudAccount}, tried by {@link Cloud#verify}. */
public final class CloudAccountsRole implements CloudAccounts {
    public static final CloudAccounts ROLE = new CloudAccountsRole();

    private CloudAccountsRole() {}

    @Override
    public @Nullable Connected saved() {
        CloudAccount a = CloudAccount.saved();
        return a == null ? null : said(a);
    }

    @Override public void forget() { CloudAccount.forget(); }

    @Override public boolean settings() { return CloudAccount.settings(); }

    @Override public void setSettings(boolean on) { CloudAccount.setSettings(on); }

    @Override public boolean media() { return CloudAccount.media(); }

    @Override public void setMedia(boolean on) { CloudAccount.setMedia(on); }

    @Override
    public CompletableFuture<Connected> connect(CloudService service, String url, String user, String secret) {
        return kept(new CloudAccount(service, url, user, secret));
    }

    @Override
    public CompletableFuture<Connected> signIn(CloudService service, String key, Consumer<URI> browser, Runnable trying) throws IOException {
        CompletableFuture<CloudAccount> back = switch (service) {
            case PCLOUD -> PCloudLogin.start(key, browser);
            case DROPBOX -> DropboxLogin.start(key, browser);
            case ICEDRIVE, OTHER -> throw new IllegalArgumentException(service + " isn't signed in through the browser");
        };
        CompletableFuture<Connected> connected = back.thenCompose(a -> {
            trying.run();
            return kept(a);
        });
        var _ = connected.whenComplete((ok, err) -> {
            if (err instanceof java.util.concurrent.CancellationException) back.cancel(false); // the port freed for the next one
        });
        return connected;
    }

    @Override
    public String appKey(CloudService service) {
        return switch (service) {
            case PCLOUD -> PCloudLogin.clientId();
            case DROPBOX -> DropboxLogin.appKey();
            case ICEDRIVE, OTHER -> "";
        };
    }

    @Override
    public String redirect(CloudService service) {
        return switch (service) {
            case PCLOUD -> PCloudLogin.REDIRECT;
            case DROPBOX -> DropboxLogin.REDIRECT;
            case ICEDRIVE, OTHER -> "";
        };
    }

    @Override
    public @Nullable String keyPage(CloudService service) {
        return service == CloudService.DROPBOX ? DropboxLogin.APPS : null;
    }

    @Override public int port() { return PCloudLogin.PORT; }

    private static CompletableFuture<Connected> kept(CloudAccount a) {
        return Cloud.verify(a).thenApply(ok -> {
            ok.save();
            return said(ok);
        });
    }

    private static Connected said(CloudAccount a) {
        return new Connected(a.service(), a.user());
    }
}

package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.support.Errors;
import app.unichat.support.I18n;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The session's vault as the cloud page and its steps use it: what they do, then a round and the vault read again; a
 * failure is the press's, said by the window; and a step's press checks first that the vault is still as the step
 * was begun for.
 */
record VaultUse(CloudSync cloud, VaultReads reads) {
    /** {@code step} done: a round, and the vault read again; failed: why, as the press's failure. */
    CompletableFuture<String> then(Context c, CompletableFuture<?> step) {
        return then(c, step, round -> { });
    }

    /** The same, {@code rounded} handed the round asked after it (what came is that round's: "Recuperar desde la nube"). */
    CompletableFuture<String> then(Context c, CompletableFuture<?> step, Consumer<CompletableFuture<CloudSync.Status>> rounded) {
        return step.handle((_, err) -> { // lgtm[java/unused-parameter] unnamed (_): CodeQL counts Java 22's unnamed parameters as ones never used
            if (err != null) throw failure(err);
            rounded.accept(round(c));
            return "";
        });
    }

    /** Something changed the vault: a round so the account says it, and the page reads it again. */
    void done(Context c) {
        var _ = round(c);
    }

    private CompletableFuture<CloudSync.Status> round(Context c) {
        CompletableFuture<CloudSync.Status> round = cloud.syncNow();
        reads.read(cloud, c.changed());
        return round;
    }

    /**
     * {@code go}, if the vault is still {@code state}: read now, since another window (or computer) may have changed it
     * after this step was drawn. Not so, the step ends, the page reads the vault again, and the press fails with
     * {@code settings.vault.changed}.
     */
    CompletableFuture<String> still(CloudSync.VaultState state, Context c, String pageId, Supplier<CompletableFuture<String>> go) {
        return cloud.vault().vaultView().thenCompose(v -> {
            if (v.state() == state) return go.get();
            c.steps().end(pageId);
            reads.read(cloud, c.changed());
            return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("settings.vault.changed")));
        });
    }

    /** {@code err} as the person reads it, for the window to say. */
    static CompletionException failure(Throwable err) {
        return new CompletionException(new IllegalStateException(Errors.message(Errors.unwrap(err))));
    }
}

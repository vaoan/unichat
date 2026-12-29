package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Something done to the vault that can't be undone (turning it off, deleting one this computer can't open, leaving one
 * gone by hand), asked twice: first whether, then what happens, with the button saying the action. While it runs, a
 * line; failed, the vault is read again: still as it was, why, "Try again" and "Cancel"; changed all the same (off with
 * part of its folder left), the page as it is now, with why above it.
 */
final class VaultAskTwice implements Step {
    /** A question's words: the two titles and questions, the yes, what's said while it runs and above why it failed ("": only why). */
    record Words(String title, String ask, String sureTitle, String what, String yes, String working, String failed) {}

    private final String pageId;
    private final VaultUse vault;
    private final CloudSync.VaultState state;
    private final Words words;
    private final Supplier<CompletableFuture<?>> go;
    private volatile boolean sure;
    private volatile boolean working;
    private volatile @Nullable String failed;

    /** @param state the vault's state it's asked in: a press once it isn't fails ({@link VaultUse#still}) */
    VaultAskTwice(String pageId, VaultUse vault, CloudSync.VaultState state, Words words, Supplier<CompletableFuture<?>> go) {
        this.pageId = pageId;
        this.vault = vault;
        this.state = state;
        this.words = words;
        this.go = go;
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, sure ? words.sureTitle() : words.title()).back();
        String why = failed;
        if (working) {
            f.text("vault.working", words.working(), "", Tone.HELP);
            return f.done();
        }
        if (why != null) {
            if (words.failed().isEmpty()) f.text("vault.failed", why, "", Tone.WARNING);
            else {
                f.text("vault.failed", words.failed(), "", Tone.WARNING);
                f.text("vault.why", why, "", Tone.PLAIN);
            }
            f.button("vault.retry", I18n.t("settings.vault.retry"), Tone.PRIMARY, () -> vault.still(state, c, pageId, () -> run(c)));
        } else if (!sure) {
            f.text("vault.ask", words.ask(), "", Tone.PLAIN);
            f.button("vault.next", I18n.t("settings.vault.turnOffNext"), Tone.PLAIN, () -> vault.still(state, c, pageId, () -> {
                sure = true;
                return CompletableFuture.completedFuture("");
            }));
        } else {
            f.text("vault.what", words.what(), "", Tone.PLAIN);
            f.button("vault.yes", words.yes(), Tone.DANGER, () -> vault.still(state, c, pageId, () -> run(c)));
        }
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    private CompletableFuture<String> run(Context c) {
        working = true; // NOPMD: UnusedAssignment, draw reads it while the step runs; the step sets it back once done
        failed = null;
        var _ = go.get().whenComplete((_, err) -> { // lgtm[java/unused-parameter] unnamed (_): CodeQL counts Java 22's unnamed parameters as ones never used
            working = false;
            if (err == null) {
                c.steps().end(pageId);
                vault.done(c);
            } else {
                failedSo(c, Errors.message(Errors.unwrap(err)));
            }
        });
        return CompletableFuture.completedFuture("");
    }

    /** Failed: the vault read again says whether it's still as it was (try again) or changed all the same. */
    private void failedSo(Context c, String why) {
        var _ = vault.cloud().vault().vaultView().whenComplete((v, unread) -> {
            if (v != null && v.state() != state) {
                vault.reads().notice(why, v.state());
                c.steps().end(pageId);
                vault.done(c);
                return;
            }
            failed = why;
            c.changed().run();
        });
    }
}

package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.support.I18n;

import java.util.concurrent.CompletableFuture;

/**
 * "Forget the vault on this computer", asked once; with a warning when this is its only computer, its code isn't
 * confirmed kept and the connected account doesn't open it: nothing may open it after.
 */
final class VaultForgetStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private final VaultView view;

    VaultForgetStep(String pageId, VaultUse vault, VaultView view) {
        this.pageId = pageId;
        this.vault = vault;
        this.view = view;
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t("settings.vault.forgetTitle")).back();
        if (onlyKey(view)) f.text("vault.forgetOnly", I18n.t("settings.vault.forgetOnly"), "", Tone.WARNING);
        f.text("vault.forgetHelp", I18n.t("settings.vault.forgetHelp"), "", Tone.PLAIN);
        f.button("vault.forgetYes", I18n.t("settings.vault.forgetYes"), Tone.DANGER,
                () -> vault.still(CloudSync.VaultState.OPEN, c, pageId, () -> vault.then(c, vault.cloud().vault().forgetHere())
                        .thenApply(s -> {
                            c.steps().end(pageId);
                            return s;
                        })));
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    /** This computer is all that opens it: one computer, its code not confirmed kept, and no account's way in. */
    static boolean onlyKey(VaultView v) {
        return v.computers().size() == 1 && v.codeUnconfirmed() && !v.ways().contains(VaultView.Way.ACCOUNT);
    }
}

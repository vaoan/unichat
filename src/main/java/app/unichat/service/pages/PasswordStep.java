package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

/** "Add a password" to the vault: typed twice (never sent back), both gone once it goes to be added. */
final class PasswordStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private volatile String first = "";
    private volatile String again = "";

    PasswordStep(String pageId, VaultUse vault) {
        this.pageId = pageId;
        this.vault = vault;
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t("settings.vault.password.add")).back();
        f.secret("vault.password.field", I18n.t("settings.vault.password.field"), I18n.t("settings.vault.password.help"), "",
                !first.isEmpty(), v -> first = v);
        f.secret("vault.password.again", I18n.t("settings.vault.password.again"), "", "", !again.isEmpty(), v -> again = v);
        f.button("vault.password.add", I18n.t("settings.vault.password.add"), Tone.PRIMARY, () -> add(c));
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    private CompletableFuture<String> add(Context c) {
        char[] password = first.toCharArray();
        boolean same = first.equals(again);
        wipe();
        if (!same) {
            Arrays.fill(password, '\0');
            return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("settings.vault.password.differ")));
        }
        return vault.still(CloudSync.VaultState.OPEN, c, pageId, () -> vault.then(c, vault.cloud().vault().addPassword(password))
                .thenApply(s -> {
                    c.steps().end(pageId);
                    return s;
                }));
    }

    @Override
    public void wipe() {
        first = "";
        again = "";
    }
}

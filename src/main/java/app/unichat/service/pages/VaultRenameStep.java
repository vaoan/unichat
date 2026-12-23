package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/** This computer's name in the vault, changed: the other computers see it after the next round. */
final class VaultRenameStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private final String name;
    private volatile @Nullable String typed;

    VaultRenameStep(String pageId, VaultUse vault, String name) {
        this.pageId = pageId;
        this.vault = vault;
        this.name = name;
    }

    @Override
    public Drawn draw(Context c) {
        String now = typed;
        Form f = new Form(pageId, I18n.t("settings.vault.rename")).back();
        f.field("rename.name", I18n.t("settings.vault.renameField"), "", now != null ? now : name, "", v -> typed = v);
        f.button("rename.save", I18n.t("settings.vault.renameSave"), Tone.PRIMARY, () -> {
            String chosen = typed;
            if (chosen == null) {
                c.steps().end(pageId);
                return CompletableFuture.completedFuture("");
            }
            return vault.still(CloudSync.VaultState.OPEN, c, pageId, () -> vault.then(c, vault.cloud().vault().renameHere(chosen))
                    .thenApply(s -> {
                        c.steps().end(pageId);
                        return s;
                    }));
        });
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }
}

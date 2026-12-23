package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.service.CloudTexts;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * A computer whose key changed, accepted only once the person says it's theirs: the vault key seals the key its slot
 * shows, so the next change of key offers it one. Done or cancelled, back to {@code back} (the key's change), or the page.
 */
final class VaultAcceptStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private final VaultView.Computer computer;
    private final Runnable accepted;
    private final @Nullable Step back;

    VaultAcceptStep(String pageId, VaultUse vault, VaultView.Computer computer, Runnable accepted, @Nullable Step back) {
        this.pageId = pageId;
        this.vault = vault;
        this.computer = computer;
        this.accepted = accepted;
        this.back = back;
    }

    @Override
    public Drawn draw(Context c) {
        String name = CloudTexts.computer(computer.label());
        Form f = new Form(pageId, I18n.t("settings.vault.change.acceptOf", name)).back();
        f.text("vault.accept.ask", I18n.t("settings.vault.change.acceptAsk", name), "", Tone.WARNING);
        f.button("vault.accept.yes", I18n.t("settings.vault.change.acceptYes"), Tone.DANGER,
                () -> vault.still(CloudSync.VaultState.OPEN, c, pageId, () -> vault.cloud().vault().acceptKey(computer.machine())
                        .handle((ok, err) -> {
                            if (err != null) throw VaultUse.failure(err);
                            accepted.run();
                            leave(c);
                            if (back == null) { // from the page: drawn again without the warning, and said
                                c.toast().accept(I18n.t("settings.vault.change.accepted", name));
                                vault.done(c);
                            }
                            return "";
                        })));
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            leave(c);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    @Override
    public void back(Steps steps, String id) {
        if (back != null) steps.begin(id, back);
        else steps.end(id);
    }

    private void leave(Context c) { back(c.steps(), pageId); }
}

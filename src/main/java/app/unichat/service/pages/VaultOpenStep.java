package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.support.I18n;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** "Open the vault" on a computer that went on without it: its ways in, and "Cancel". */
final class VaultOpenStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private final VaultWaysIn waysIn;
    private final Set<VaultView.Way> ways;
    private final String window;

    VaultOpenStep(String pageId, VaultUse vault, VaultWaysIn waysIn, Set<VaultView.Way> ways, String window) {
        this.pageId = pageId;
        this.vault = vault;
        this.waysIn = waysIn;
        this.ways = ways;
        this.window = window;
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t("settings.vault.openIt")).back();
        f.text("vault.declined", I18n.t("settings.vault.declined"), "", Tone.PLAIN);
        waysIn.add(f, c, vault, ways, round -> c.steps().end(pageId));
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    @Override
    public void wipe() { waysIn.forget(window); }
}

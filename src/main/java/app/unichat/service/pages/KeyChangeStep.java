package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.service.CloudTexts;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Changing the vault's key, alone or to take a computer out (a removed computer still holds the key, so only a new one
 * shuts it out): the computers read again (only those listed now get the key), each that will get it, flagging one that
 * came after the last removal or that this computer hasn't seen, and one whose key changed (it gets nothing unless the
 * person accepts it first); then the new recovery code, the ways in that went (to add again) and who was refused.
 * Computers' names come from the account: shown as text only.
 */
final class KeyChangeStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private final VaultView.@Nullable Computer removing;
    private final Random random;
    /** Those listed as getting the new key: no other is offered it. */
    private final Set<String> confirmed = ConcurrentHashMap.newKeySet();
    private volatile @Nullable VaultView now;
    private volatile @Nullable String unreadable;
    private volatile boolean going;
    private volatile CloudSync.@Nullable KeyChanged result;
    private volatile @Nullable CodeStep code;

    /** Begun: the computers are read again at once ({@code c} hears when they're in). */
    KeyChangeStep(String pageId, VaultUse vault, VaultView.@Nullable Computer removing, Random random, Context c) {
        this.pageId = pageId;
        this.vault = vault;
        this.removing = removing;
        this.random = random;
        var _ = vault.cloud().vault().vaultView().whenComplete((v, err) -> {
            if (err != null) unreadable = I18n.t("settings.vault.unreadable", Errors.message(Errors.unwrap(err)));
            else if (v.state() != CloudSync.VaultState.OPEN) unreadable = I18n.t("cloud.error.vaultNotOpen");
            else {
                for (VaultView.Computer m : v.computers()) {
                    if (!m.keyChanged() && !isRemoved(m)) confirmed.add(m.machine());
                }
                now = v;
            }
            c.changed().run();
        });
    }

    @Override
    public Drawn draw(Context c) {
        VaultView.Computer out = removing;
        String title = out == null ? I18n.t("settings.vault.change.title")
                : I18n.t("settings.vault.change.titleRemove", CloudTexts.computer(out.label()));
        Form f = new Form(pageId, title).back();
        CloudSync.KeyChanged done = result;
        VaultView v = now;
        String why = unreadable;
        if (done != null) result(f, c, done);
        else if (why != null) f.text("vault.change.unreadable", why, "", Tone.WARNING);
        else if (v == null) f.text("vault.reading", I18n.t("settings.vault.reading"), "", Tone.HELP);
        else confirm(f, c, v, out);
        if (done == null) {
            f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
                c.steps().end(pageId);
                return CompletableFuture.completedFuture("");
            });
        }
        return f.done();
    }

    /** Who gets the new key, and the change asked for. */
    private void confirm(Form f, Context c, VaultView v, VaultView.@Nullable Computer out) {
        f.text("vault.change.help", I18n.t("settings.vault.change.receive"), I18n.t("settings.vault.change.help"), Tone.PLAIN);
        for (VaultView.Computer m : v.computers()) {
            if (isRemoved(m)) continue;
            String name = CloudTexts.computer(m.label());
            if (m.keyChanged() && !confirmed.contains(m.machine())) {
                f.text("vault.change." + m.machine(), I18n.t("settings.vault.change.refused", name), "", Tone.WARNING);
                f.button("vault.computer." + m.machine() + ".accept", I18n.t("settings.vault.change.accept"), Tone.PLAIN,
                        () -> begin(c, new VaultAcceptStep(pageId, vault, m, () -> confirmed.add(m.machine()), this)));
                f.a11y(I18n.t("settings.vault.change.acceptOf", name));
                continue;
            }
            if (m.keyChanged()) {
                f.text("vault.change." + m.machine(), I18n.t("settings.vault.change.accepted", name), "", Tone.OK);
                continue;
            }
            f.text("vault.change." + m.machine(), VaultGroup.name(m), flag(m), flag(m).isEmpty() ? Tone.PLAIN : Tone.WARNING);
        }
        if (out != null) {
            f.text("vault.change.removing", I18n.t("settings.vault.change.removing", CloudTexts.computer(out.label())), "", Tone.PLAIN);
        }
        f.button("vault.change.go", I18n.t(out == null ? "settings.vault.change.confirm" : "settings.vault.change.confirmRemove"),
                Tone.DANGER, () -> go(out));
        if (going) f.disabled();
    }

    private CompletableFuture<String> go(VaultView.@Nullable Computer out) {
        going = true; // NOPMD: UnusedAssignment, read by a draw while the change runs (the button off), reset when it ends
        Set<String> to = Set.copyOf(confirmed);
        CompletableFuture<CloudSync.KeyChanged> change = out == null ? vault.cloud().vault().rotateKey(to)
                : vault.cloud().vault().removeAndChangeKey(out.machine(), to);
        return change.handle((r, err) -> {
            going = false;
            if (err != null) throw VaultUse.failure(err);
            String newCode = r.code();
            if (newCode != null) code = new CodeStep(pageId, vault, newCode, "", random);
            result = r;
            var _ = vault.cloud().syncNow();
            return "";
        });
    }

    /** After the change: the new code to keep (when the vault had one), what went, who was refused, and "Done". */
    private void result(Form f, Context c, CloudSync.KeyChanged r) {
        CodeStep shown = code;
        if (shown != null) shown.add(f, c, () -> { });
        for (String way : r.dropped()) {
            String name = I18n.t("settings.vault.way." + way);
            f.text("vault.change.dropped." + way, I18n.t("settings.vault.change.dropped", name), "", Tone.WARNING);
            if ("PASSWORD".equals(way)) {
                f.button("vault.change.addAgain", I18n.t("settings.vault.change.addAgain"), Tone.PLAIN,
                        () -> begin(c, new PasswordStep(pageId, vault)));
                f.a11y(I18n.t("settings.vault.change.addAgainOf", name));
            }
        }
        for (var refused : r.refused().entrySet()) {
            f.text("vault.change.refused." + refused.getKey(),
                    I18n.t("settings.vault.change.refusedAfter", CloudTexts.computer(refused.getValue())), "", Tone.WARNING);
        }
        if (!r.left().isEmpty()) f.text(I18n.n("settings.vault.change.left", r.left().size()), Tone.HELP);
        if (r.resealFailed()) f.text(I18n.t("settings.vault.change.resealFailed"), Tone.HELP);
        f.button("vault.change.done", I18n.t("settings.vault.change.done"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            vault.reads().read(vault.cloud(), c.changed());
            return CompletableFuture.completedFuture("");
        });
    }

    private boolean isRemoved(VaultView.Computer m) {
        VaultView.Computer out = removing;
        return out != null && out.machine().equals(m.machine());
    }

    /** What to look at in a computer before it gets the key: new since the last removal, or never seen here. */
    private static String flag(VaultView.Computer m) {
        String name = CloudTexts.computer(m.label());
        if (m.newSinceRemoval()) return I18n.t("settings.vault.change.newSince", name);
        return m.unseen() ? I18n.t("settings.vault.change.unseen", name) : "";
    }

    private CompletableFuture<String> begin(Context c, Step s) {
        c.steps().begin(pageId, s);
        return CompletableFuture.completedFuture("");
    }

    @Override
    public void wipe() {
        CodeStep shown = code;
        if (shown != null) shown.wipe();
    }
}

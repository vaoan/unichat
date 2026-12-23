package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.service.CloudTexts;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Opening;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Nube → Bóveda, under a connected account, drawn from the vault as last read ({@link VaultReads}): make it,
 * open it on a new computer or go on without it, and, open, its ways in and computers, this computer's name,
 * forgetting it here and turning it off. What can't be undone is asked twice ({@link VaultAskTwice}).
 */
final class VaultGroup {
    private final String pageId;
    private final VaultReads reads = new VaultReads();
    private final VaultWaysIn waysIn = new VaultWaysIn();
    /** What the passkey probe said last (only when it was asked for). */
    private volatile String probeSaid = "";

    VaultGroup(String pageId) {
        this.pageId = pageId;
    }

    /** The vault's group for {@code c}'s window, its account connected to {@code cloud}. */
    void add(Form f, Context c, CloudSync cloud) {
        VaultUse vault = new VaultUse(cloud, reads);
        f.group(I18n.t("settings.vault.title"));
        reads.readIfStale(cloud, c.changed());
        VaultView v = reads.view();
        String unreadable = reads.unreadable();
        if (unreadable != null) {
            f.text("vault.unreadable", I18n.t("settings.vault.unreadable", unreadable), "", Tone.WARNING);
            f.button("vault.retry", I18n.t("settings.vault.retry"), Tone.PLAIN, () -> {
                reads.read(cloud, c.changed());
                return CompletableFuture.completedFuture("");
            });
        } else if (v == null) {
            f.text("vault.reading", I18n.t("settings.vault.reading"), "", Tone.HELP);
        } else {
            String notice = reads.notice();
            if (notice != null) f.text("vault.notice", notice, "", Tone.WARNING);
            state(f, c, vault, v);
        }
        probe(f, c);
    }

    private void state(Form f, Context c, VaultUse vault, VaultView v) {
        switch (v.state()) {
            case NONE -> {
                f.text("vault.off", I18n.t("settings.vault.offTitle"), I18n.t("settings.vault.offHelp"), Tone.PLAIN);
                f.button("vault.create", I18n.t("settings.vault.create"), Tone.PRIMARY,
                        () -> vault.then(c, vault.cloud().vault().createVault()));
            }
            case LOCKED -> locked(f, c, vault, v, I18n.t("settings.vault.locked"), true);
            case REMOVED -> locked(f, c, vault, v, I18n.t("settings.vault.removed"), false);
            case UNRECOGNIZED -> locked(f, c, vault, v, I18n.t("settings.vault.unrecognized"), false);
            case DECLINED -> {
                f.text("vault.declined", I18n.t("settings.vault.declinedTitle"), I18n.t("settings.vault.declined"), Tone.PLAIN);
                f.button("vault.openIt", I18n.t("settings.vault.openIt"), Tone.PRIMARY,
                        () -> begin(c, new VaultOpenStep(pageId, vault, waysIn, v.ways(), c.window())));
            }
            case MISSING -> {
                f.text("vault.missing", I18n.t("settings.vault.missingTitle"), I18n.t("settings.vault.missing"), Tone.WARNING);
                f.button("vault.leaveMissing", I18n.t("settings.vault.missingLeave"), Tone.PLAIN, () -> begin(c,
                        new VaultAskTwice(pageId, vault, CloudSync.VaultState.MISSING, words("missingLeave", "missingAsk", "missingSure",
                                "missingWhat", "missingYes", "reading", ""), () -> vault.cloud().vault().leaveMissingVault())));
            }
            case OPEN -> open(f, c, vault, v);
        }
    }

    /** Not open here: why, its ways in, and (locked, not removed) going on without it, or deleting it to start again. */
    private void locked(Form f, Context c, VaultUse vault, VaultView v, String why, boolean offerDecline) {
        f.text("vault.why", why, "", Tone.PLAIN);
        waysIn.add(f, c, vault, v.ways(), () -> { });
        if (!offerDecline) return;
        f.text(I18n.t("settings.vault.declineHelp"), Tone.HELP);
        f.button("vault.decline", I18n.t("settings.vault.decline"), Tone.PLAIN, () -> vault.then(c, vault.cloud().vault().declineVault(true)));
        f.text(I18n.t("settings.vault.deleteLockedHelp"), Tone.HELP);
        f.button("vault.deleteLocked", I18n.t("settings.vault.deleteLocked"), Tone.DANGER, () -> begin(c,
                new VaultAskTwice(pageId, vault, CloudSync.VaultState.LOCKED, words("deleteLocked", "deleteLockedAsk", "missingSure",
                        "deleteLockedWhat", "deleteLockedYes", "reading", ""), () -> vault.cloud().vault().deleteLockedVault())));
    }

    /** Open here: what that means, this computer's name, its ways in and computers, and what can be done with it. */
    private void open(Form f, Context c, VaultUse vault, VaultView v) {
        f.text("vault.open", I18n.t("settings.vault.open"), "", Tone.OK);
        if (v.codeUnconfirmed()) f.text("vault.code.notKept", I18n.t("settings.vault.code.notKept"), "", Tone.WARNING);
        v.computers().stream().filter(VaultView.Computer::here).findFirst().ifPresent(here -> {
            f.text("vault.here", I18n.t("settings.vault.thisComputer", CloudTexts.computer(here.label())), "", Tone.PLAIN);
            f.button("vault.rename", I18n.t("settings.vault.rename"), Tone.PLAIN,
                    () -> begin(c, new VaultRenameStep(pageId, vault, here.label())));
        });
        f.group(I18n.t("settings.vault.ways"), I18n.t("settings.vault.waysHelp"));
        for (VaultView.Way w : VaultView.Way.values()) {
            if (v.ways().contains(w)) f.text("vault.way." + w.name(), I18n.t("settings.vault.way." + w.name()), "", Tone.PLAIN);
        }
        f.group(I18n.t("settings.vault.computers"), I18n.t("settings.vault.computersHelp"));
        for (VaultView.Computer m : v.computers()) {
            f.text("vault.computer." + m.machine(), name(m), "", Tone.PLAIN);
        }
        f.group(I18n.t("settings.vault.keyTitle"), I18n.t("settings.vault.keyHelp"));
        f.button("vault.forget", I18n.t("settings.vault.forget"), Tone.DANGER, () -> begin(c, new VaultForgetStep(pageId, vault, v)));
        f.button("vault.turnOff", I18n.t("settings.vault.turnOff"), Tone.DANGER, () -> begin(c,
                new VaultAskTwice(pageId, vault, CloudSync.VaultState.OPEN, words("turnOffTitle", "turnOffAsk", "turnOffSure",
                        "turnOffWhat", "turnOffYes", "turnOffWorking", "turnOffFailed"), () -> vault.cloud().vault().turnOffVault())));
    }

    /** A computer by its name (text from the account, one line of 64 at most), with when this one first saw it. */
    static String name(VaultView.Computer m) {
        String name = CloudTexts.computer(m.label());
        if (m.here()) return I18n.t("settings.vault.computer.here", name);
        if (m.firstSeen() == null) return name;
        String when = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.locale()).withZone(ZoneId.systemDefault())
                .format(m.firstSeen());
        return I18n.t("settings.vault.computer.seen", name, when);
    }

    /** "Try the passkey (test)", only when the probe was asked for: opens its page and says what it found. */
    private void probe(Form f, Context c) {
        if (!Core.passkeyProbe().asked()) return;
        f.group(I18n.t("settings.vault.probe.title"), I18n.t("settings.vault.probe.help", Core.passkeyProbe().file()));
        f.button("vault.passkey", I18n.t("settings.vault.probe.run"), Tone.PLAIN, () -> {
            var _ = Core.passkeyProbe().run(uri -> {
                said(c, I18n.t("settings.vault.probe.opened", uri)); // the address on screen too: there may be no browser
                Opening.web(uri.toString());
            }, found -> said(c, found)).whenComplete((ok, err) -> {
                if (err != null && !(err instanceof java.util.concurrent.CancellationException)) {
                    said(c, Errors.message(Errors.unwrap(err)));
                }
            });
            return CompletableFuture.completedFuture("");
        });
        String said = probeSaid;
        if (!said.isEmpty()) f.text("vault.passkey.said", said, "", Tone.HELP);
    }

    private void said(Context c, String text) {
        probeSaid = text;
        c.changed().run();
    }

    private CompletableFuture<String> begin(Context c, Step s) {
        c.steps().begin(pageId, s);
        return CompletableFuture.completedFuture("");
    }

    /** The words of a question asked twice, by their keys under {@code settings.vault.}; no {@code failed}: only why is said. */
    private static VaultAskTwice.Words words(String title, String ask, String sure, String what, String yes, String working,
                                             String failed) {
        return new VaultAskTwice.Words(t(title), t(ask), t(sure), t(what), t(yes), t(working), failed.isEmpty() ? "" : t(failed));
    }

    private static String t(String key) { return I18n.t("settings.vault." + key); }
}

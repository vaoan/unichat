package app.unichat.service.pages;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.service.CloudTexts;
import app.unichat.service.Session;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.security.SecureRandom;
import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Nube: the person's own storage (pCloud, Dropbox, Icedrive, any WebDAV). Connecting tries the login first and
 * says why it didn't work ({@link CloudConnect}); once connected, who, how the last round went, a round now, and what is
 * kept the same everywhere. The vault follows (its own groups).
 */
final class CloudPage implements PageMaker {
    private final CloudConnect connect = new CloudConnect();
    /** The groups of a recovery code asked back are picked by a strong random: nobody guesses which. */
    private final VaultGroup vault = new VaultGroup("cloud", new SecureRandom());

    @Override public String id() { return "cloud"; }

    @Override public String titleKey() { return "settings.nav.cloud"; }

    @Override public boolean listed() { return true; }

    @Override public boolean followsCloud() { return true; }

    @Override
    public void left(String window) {
        connect.left(window);
        connect.forget(window); // what it typed (an app key, a password) stays no longer than the page
        vault.left(window);
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.cloud.intro"), Tone.HELP);
        Session s = c.session();
        CloudSync cloud = s == null ? null : s.cloud();
        if (cloud == null) return f.text("cloud.unavailable", I18n.t("settings.cloud.unavailable"), "", Tone.HELP).done();
        CloudAccounts accounts = Core.cloudAccounts();
        CloudAccounts.Connected saved = accounts.saved();
        if (saved == null) connect.add(f, c, a -> { var _ = cloud.syncNow(); });
        else connected(f, c, cloud, saved);
        f.group(I18n.t("settings.cloud.what"));
        f.toggle("cloud.settings", I18n.t("settings.cloud.settings"), I18n.t("settings.cloud.settingsHelp"), accounts.settings(),
                accounts::setSettings);
        f.toggle("cloud.media", I18n.t("settings.cloud.media"), I18n.t("settings.cloud.mediaHelp"), accounts.media(), accounts::setMedia);
        if (saved != null) vault.add(f, c, cloud, saved);
        return f.done();
    }

    /** Who's connected, how the last round went (followed while a window shows it), a round now, and disconnecting. */
    private static void connected(Form f, Context c, CloudSync cloud, CloudAccounts.Connected a) {
        CloudSync.Status st = cloud.status();
        CloudSync.Activity act = st.now();
        String said = CloudTexts.status(st, c.clock().instant());
        f.group(I18n.t("settings.cloud.account"));
        f.text("cloud.as", I18n.t("settings.cloud.as", CloudConnect.serviceName(a.service()), a.user()), "", Tone.PLAIN);
        f.text("cloud.status", said, "", st.error() != null ? Tone.WARNING : Tone.HELP);
        if (act != null) f.progress("cloud.progress", said, fraction(act)).a11y(said);
        f.button("cloud.syncNow", I18n.t("settings.cloud.syncNow"), Tone.PLAIN, () -> round(c, cloud.syncNow()));
        if (act != null) f.disabled();
        f.button("cloud.verifyNow", I18n.t("settings.cloud.verifyNow"), Tone.PLAIN, () -> round(c, cloud.verifyNow()));
        if (act != null) f.disabled();
        f.button("cloud.disconnect", I18n.t("settings.cloud.disconnect"), Tone.PLAIN, () -> {
            Core.cloudAccounts().forget();
            return CompletableFuture.completedFuture("");
        });
    }

    /** How far a round's counted step is (uploading, checking), or null while it can't be said. */
    static @Nullable Double fraction(CloudSync.Activity act) {
        boolean counted = act.step() == CloudSync.Step.UPLOADING || act.step() == CloudSync.Step.VERIFYING;
        return counted && act.total() > 0 ? (double) act.done() / act.total() : null;
    }

    /** A round asked for: the page is drawn again as it goes (the cloud tells) and once it's done. */
    private static CompletableFuture<String> round(Context c, CompletableFuture<CloudSync.Status> going) {
        c.changed().run();
        var _ = going.whenComplete((s, e) -> c.changed().run());
        return CompletableFuture.completedFuture("");
    }
}

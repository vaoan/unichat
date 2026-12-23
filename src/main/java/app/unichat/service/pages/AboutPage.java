package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Release;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.UpdateCheck;
import app.unichat.support.AppVersion;
import app.unichat.support.ErrorReport;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Acerca de: the version and updates, help with errors, the risk of unofficial bridges, the license. What a
 * check found, and whether the logs opened or the report was copied, is the core's: every window shows it alike.
 */
final class AboutPage implements PageMaker {
    private volatile boolean checking;
    private volatile @Nullable UpdateCheck checked;
    private volatile boolean openFailed;
    private volatile boolean copied;

    @Override public String id() { return "about"; }

    @Override public String titleKey() { return "settings.nav.about"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.about.text"), Tone.HELP);
        updates(f, c);
        errors(f, c);
        f.group(I18n.t("settings.about.groupAccounts"));
        f.text(I18n.t("accounts.riskNotice"), Tone.WARNING);
        f.text(I18n.t("settings.about.license"), Tone.HELP);
        return f.done();
    }

    @SuppressWarnings("PMD.UnusedAssignment") // read by the next draw, on any thread: the check runs on its own
    private void updates(Form f, Context c) {
        f.group(I18n.t("settings.about.groupUpdates"));
        f.text("about.version", I18n.t("settings.about.check", AppVersion.current()), I18n.t("settings.about.checkHelp"), Tone.PLAIN);
        f.button("about.check", I18n.t("settings.about.checkButton"), Tone.PLAIN, () -> {
            checking = true;
            c.changed().run();
            var _ = Core.updates().checkNow().whenComplete((r, e) -> {
                checked = r != null ? r : new UpdateCheck(UpdateCheck.Outcome.FAILED, null);
                checking = false;
                c.changed().run();
            });
            return CompletableFuture.completedFuture("");
        });
        if (checking) {
            f.disabled();
            f.text("about.status", I18n.t("settings.about.checking"), "", Tone.PLAIN);
            return;
        }
        UpdateCheck r = checked;
        if (r == null) return;
        switch (r.outcome()) {
            case UP_TO_DATE -> f.text("about.status", I18n.t("settings.about.upToDate", AppVersion.current()), "", Tone.OK);
            case FAILED -> f.text("about.status", I18n.t("settings.about.checkFailed"), "", Tone.WARNING);
            case NEWER -> {
                Release newer = Objects.requireNonNull(r.release(), "a check gives NEWER with the release it found");
                f.text("about.status", I18n.t("update.available", newer.shown()), "", Tone.OK);
                f.link("about.download", I18n.t("settings.about.downloadLink", newer.shown()), newer.url());
            }
        }
    }

    private void errors(Form f, Context c) {
        Path logs = Core.preferences().dir().resolve("logs");
        f.group(I18n.t("settings.about.groupErrors"));
        f.text("about.logs", I18n.t("settings.about.logs"), logs.toString(), Tone.PLAIN);
        f.button("about.openLogs", I18n.t(openFailed ? "settings.about.openLogsFailed" : "settings.about.openLogs"), Tone.PLAIN, () -> {
            Opening.folder(logs, () -> {
                openFailed = true;
                c.changed().run();
            });
            return CompletableFuture.completedFuture("");
        });
        f.text("about.report", I18n.t("settings.about.report"), I18n.t("settings.about.reportHelp"), Tone.PLAIN);
        f.button("about.copyReport", I18n.t(copied ? "settings.about.copied" : "settings.about.copyReport"), Tone.PLAIN, () ->
                CompletableFuture.supplyAsync(() -> ErrorReport.of(logs.resolve("unichat.log")), Thread::startVirtualThread)
                        .thenApply(report -> {
                            copied = true;
                            c.changed().run();
                            return report;
                        }));
    }
}

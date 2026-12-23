package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** Ajustes → Privacidad: what others see of you, and what stays on this computer. */
final class PrivacyPage implements PageMaker {
    /** Where deleting the logs is: not asked, running, or done. */
    private enum Clearing { NOT_ASKED, RUNNING, DONE }

    private volatile Clearing clearing = Clearing.NOT_ASKED;

    @Override public String id() { return "privacy"; }

    @Override public String titleKey() { return "settings.nav.privacy"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group(I18n.t("settings.privacy.groupIndicators"));
        f.choice("privacy.readReceipts", I18n.t("settings.privacy.readReceipts"), I18n.t("settings.privacy.readReceiptsHelp"),
                List.of(Preferences.ReadReceipts.values()).stream()
                        .map(r -> AppearancePage.option(r.name(), I18n.t("settings.privacy.readReceipts." + r.name()))).toList(),
                s.readReceipts().name(), v -> s.setReadReceipts(Preferences.ReadReceipts.valueOf(v)));
        f.toggle("privacy.typing", I18n.t("settings.privacy.typing"), I18n.t("settings.privacy.typingHelp"),
                s.sendTypingNotifications(), s::setSendTypingNotifications);
        f.group(I18n.t("settings.privacy.groupLocal"));
        f.text("privacy.dataFolder", I18n.t("settings.privacy.dataFolder"), s.dir().toString(), Tone.PLAIN);
        numbers(f, "privacy.media", I18n.t("settings.privacy.mediaSpace"), I18n.t("settings.privacy.mediaSpaceHelp"),
                List.of(500, 1024, 5120), PrivacyPage::size, mb -> I18n.t("settings.privacy.mediaSpaceUse", size(mb)),
                s.mediaCacheMb(), s::setMediaCacheMb);
        f.section(I18n.t("settings.privacy.stickerSpace"));
        f.text(I18n.t("settings.privacy.stickerSpaceHelp"), Tone.HELP);
        numbers(f, "privacy.stickerCount", I18n.t("settings.privacy.stickerCount"), "", List.of(200, 500, 1000, 2000),
                String::valueOf, n -> I18n.t("settings.privacy.stickerCountUse", n), s.stickerCacheCount(), s::setStickerCacheCount);
        numbers(f, "privacy.stickerMb", I18n.t("settings.privacy.stickerMb"), "", List.of(256, 1024, 2048, 5120),
                PrivacyPage::size, mb -> I18n.t("settings.privacy.stickerMbUse", size(mb)), s.stickerCacheMb(), s::setStickerCacheMb);
        logs(f, s, c);
        f.group(I18n.t("settings.privacy.groupUpdates"));
        f.toggle("privacy.checkUpdates", I18n.t("settings.privacy.checkUpdates"), I18n.t("settings.privacy.checkUpdatesHelp"),
                s.checkUpdates(), v -> {
                    s.setCheckUpdates(v);
                    Core.updates().settingChanged();
                });
        f.toggle("privacy.linkPreviews", I18n.t("settings.privacy.linkPreviews"), I18n.t("settings.privacy.linkPreviewsHelp"),
                s.linkPreviews(), s::setLinkPreviews);
        return f.done();
    }

    /** Logs never hold personal data (Redactor) and are deleted after the chosen days. */
    @SuppressWarnings("PMD.UnusedAssignment") // read by the next draw, on any thread: deleting runs on its own
    private void logs(Form f, Preferences s, Context c) {
        f.group(I18n.t("settings.privacy.groupLogs"));
        IntFunction<String> days = d -> I18n.n("common.days", d);
        numbers(f, "privacy.logsAfter", I18n.t("settings.privacy.logsAfter"), I18n.t("settings.privacy.logsAfterHelp"),
                List.of(1, 7, 30), days, d -> I18n.t("settings.privacy.logsAfterDays", days.apply(d)), s.logRetentionDays(), d -> {
                    s.setLogRetentionDays(d);
                    Core.logs().deleteOlderThan(Duration.ofDays(d));
                });
        String label = switch (clearing) {
            case NOT_ASKED -> I18n.t("settings.privacy.clearButton");
            case RUNNING -> I18n.t("settings.privacy.clearing");
            case DONE -> I18n.t("settings.privacy.cleared");
        };
        f.text(I18n.t("settings.privacy.clearNowHelp"), Tone.HELP);
        f.button("privacy.clearLogs", label, Tone.PLAIN, () -> {
            clearing = Clearing.RUNNING;
            c.changed().run();
            Thread.ofVirtual().name("clear-logs").start(() -> {
                try {
                    Core.logs().clearAll();
                } finally {
                    clearing = Clearing.DONE;
                    c.changed().run();
                }
            });
            return CompletableFuture.completedFuture("");
        }).a11y(I18n.t("settings.privacy.clearNow"));
        if (clearing == Clearing.RUNNING) f.disabled();
    }

    /** A choice among numbers, each shown and said its own way. */
    private static void numbers(Form f, String id, String label, String help, List<Integer> values, IntFunction<String> shown,
                                IntFunction<String> said, int now, IntConsumer apply) {
        List<Option> options = values.stream().map(v -> new Option(String.valueOf(v), shown.apply(v), said.apply(v), "")).toList();
        f.choice(id, label, help, options, String.valueOf(now), v -> apply.accept(Integer.parseInt(v)));
    }

    /** 500 MB, 1 GB, 5 GB. */
    private static String size(int mb) { return mb < 1024 ? mb + " MB" : mb / 1024 + " GB"; }
}

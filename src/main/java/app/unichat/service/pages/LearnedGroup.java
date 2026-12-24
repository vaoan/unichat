package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.LastLearned;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.StyleDiff;
import app.unichat.api.StyleStore;
import app.unichat.support.Formats;
import app.unichat.support.I18n;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Ajustes → Escribir con IA's "what it learned last": when learning last changed how the person writes, the traits it
 * added and removed, a way to undo it, and how many corrections wait for the next draft.
 */
final class LearnedGroup {
    void add(Form f) {
        StyleStore style = Core.style();
        LastLearned last = style.lastLearned();
        f.group(I18n.t("settings.ai.lastLearned"));
        if (last == null) {
            f.text("learned.when", I18n.t("settings.ai.lastLearnedNone"), "", Tone.PLAIN);
        } else {
            f.text("learned.when", stamp(last.when()), "", Tone.PLAIN);
            StyleDiff changes = last.changes();
            if (changes.isEmpty()) f.text("learned.added", I18n.t("settings.ai.lastNoChange"), "", Tone.HELP);
            else if (!changes.added().isEmpty()) f.text("learned.added", traits(I18n.t("settings.ai.lastAdded"), changes.added()), "", Tone.HELP);
            if (!changes.removed().isEmpty()) {
                f.text("learned.removed", traits(I18n.t("settings.ai.lastRemoved"), changes.removed()), "", Tone.HELP);
            }
        }
        f.text(I18n.t("settings.ai.undoLastHelp"), Tone.HELP);
        f.button("learned.undo", I18n.t("settings.ai.undoLast"), Tone.PLAIN, () -> {
            var _ = style.undoLast();
            return CompletableFuture.completedFuture("");
        });
        if (last == null) f.disabled();
        f.text("learned.pending", I18n.n("settings.ai.pending", style.pendingCount()), I18n.t("settings.ai.pendingHelp"), Tone.PLAIN);
    }

    private static String stamp(Instant t) {
        ZoneId zone = ZoneId.systemDefault();
        return I18n.t("settings.ai.lastLearnedWhen", Formats.daySeparator(t, Instant.now(), zone), Formats.time(t, zone));
    }

    /** {@code title} and a line per trait. */
    private static String traits(String title, List<String> traits) {
        StringBuilder b = new StringBuilder(title);
        for (String t : traits) b.append("\n• ").append(t);
        return b.toString();
    }
}

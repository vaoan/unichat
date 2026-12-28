package app.unichat.service;

import app.unichat.model.SavedText;
import app.unichat.support.I18n;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The versions of what a message said as every window shows them ({@link Saving#versions}): what each is (as it came,
 * written before the AI corrected it, corrected, edited), when (as sent, for one as sent or written; else when it was
 * seen) and who, in the core's words and zone. Pure, tested.
 */
public final class SavedVersions {
    private SavedVersions() {}

    /** {@code versions} (oldest first, as {@link Saving#said} gives them), each said with its time in {@code zone}. */
    public static List<Saving.Version> of(List<SavedText> versions, ZoneId zone) {
        List<Saving.Version> out = new ArrayList<>();
        List<SavedText.Mark> marks = SavedText.marks(versions);
        for (int i = 0; i < versions.size(); i++) {
            SavedText t = versions.get(i);
            SavedText.Mark mark = marks.get(i);
            boolean asSent = mark == SavedText.Mark.SENT || mark == SavedText.Mark.WRITTEN;
            String when = when(asSent ? t.at() : t.seen(), zone);
            String meta = mark == SavedText.Mark.SENT ? I18n.t("savedText.version", when, t.from())
                    : I18n.t("savedText.marked", when, t.from(), I18n.t("autosave.texts." + mark.name()));
            out.add(new Saving.Version(meta, t.text()));
        }
        return List.copyOf(out);
    }

    /** The same in the core's zone ({@link WindowViews#CLOCK}). */
    public static List<Saving.Version> of(List<SavedText> versions) {
        return of(versions, WindowViews.CLOCK.getZone());
    }

    private static String when(Instant at, ZoneId zone) {
        return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", I18n.locale()).format(at.atZone(zone));
    }
}

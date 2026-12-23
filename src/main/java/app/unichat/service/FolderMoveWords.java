package app.unichat.service;

import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

/** What a window says after a save folder changed: how many saved files moved with it, or why none could. */
public final class FolderMoveWords {
    private FolderMoveWords() {}

    /** The words for a move that ended with {@code moved} files, or failed with {@code err}; null when nothing is worth saying. */
    public static @Nullable String of(@Nullable Integer moved, @Nullable Throwable err) {
        if (err != null) return I18n.t("autosave.moveFailed", Errors.message(err));
        if (moved != null && moved > 0) return I18n.n("autosave.moved", moved);
        return null;
    }
}

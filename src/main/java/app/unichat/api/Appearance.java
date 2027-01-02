package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * How a window looks, as the core says from the person's settings and their computer's: every window applies it the
 * same, and hears it again when it changes (a choice in any window, or one from another computer through the cloud).
 */
public interface Appearance {
    /**
     * Everything that changes how a window looks.
     *
     * @param language the language in use, its code ("es"), never "auto"
     * @param accent the accent colour, "#RRGGBB"
     * @param textScale the text size, 1 being the usual
     * @param systemHighContrast whether the computer asks for more contrast (what {@code SYSTEM} follows)
     * @param systemReducedMotion whether the computer asks for less motion (what {@code SYSTEM} follows)
     * @param aiButtons whether the AI's buttons are shown beside the message box
     * @param showInDock whether the app shows in the Dock (a Mac's)
     * @param suggestStickers whether the stickers of the one emoji typed are offered above the message box
     */
    record Look(String language, Preferences.Theme theme, String accent, double textScale, Preferences.Mode highContrast,
                boolean systemHighContrast, boolean readableFont, boolean wideSpacing, Preferences.Mode reduceMotion,
                boolean systemReducedMotion, boolean strongFocus, boolean compactList, boolean networkBadges,
                boolean alwaysShowActions, boolean aiButtons, boolean showInDock, boolean suggestStickers) {}

    /** How the window looks now. */
    @Reads
    Look look();

    /**
     * {@code l} hears each new look (changes in a row told once), or nothing more with null; on any thread. A new look is
     * one other than the last told, the first one other than the look as {@code l} began listening: a window that read
     * {@link #look()} before it listened reads it once more after.
     */
    void onChanged(@Nullable Consumer<Look> l);
}

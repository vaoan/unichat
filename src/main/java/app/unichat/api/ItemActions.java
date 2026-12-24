package app.unichat.api;

import java.util.concurrent.CompletableFuture;

/**
 * What a window sends for the items the core drew for it ({@link SettingsPages.Item}): a value typed or chosen, and a
 * press. Settings' pages and a sign-in's group take the same, so one control draws an item wherever it is.
 */
public interface ItemActions {
    /** Sets item {@code itemId} to {@code value}; refused when what's drawn doesn't offer it or the value isn't one it takes. */
    void set(String itemId, String value);

    /**
     * Presses item {@code itemId} ({@code option} "" for a button, an option's id for a menu): answers text for the
     * window's clipboard, "" for none. Refused for an item not drawn now, or off.
     */
    CompletableFuture<String> press(String itemId, String option);
}

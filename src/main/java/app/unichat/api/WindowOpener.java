package app.unichat.api;

import org.jspecify.annotations.Nullable;

/** Opens Unichat's window (a notice clicked, the tray, Unichat opened again): the one there, or a new one. */
@FunctionalInterface
public interface WindowOpener {
    /** Opens the window at {@code chatId} (a notice's target: {@link NotificationTarget}), or where it was with null. */
    void open(@Nullable String chatId);
}

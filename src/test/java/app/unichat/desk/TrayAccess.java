package app.unichat.desk;

import org.jspecify.annotations.Nullable;

/** For tests outside the package: the chat of the last notification or reminder {@code n} posted, null when none. */
public final class TrayAccess {
    private TrayAccess() {}

    public static @Nullable String lastChatId(Tray n) {
        return n.lastChatId();
    }
}

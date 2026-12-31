package app.unichat.support;

import java.util.List;

/** What a computer answers {@link SystemLook}'s questions with, for tests. */
public final class SystemLookAnswers {
    private SystemLookAnswers() {}

    /** "Yes" to more contrast in each system's words (Windows' flags, macOS' 1, GNOME's true). */
    public static String yes(List<String> cmd) {
        return switch (cmd.getFirst()) {
            case "reg" -> "    Flags    REG_SZ    1";
            case "defaults" -> "1";
            default -> "true";
        };
    }

    /** "No" to all of it, as a computer that was never asked (a light theme, no contrast, every animation on). */
    public static String no(List<String> cmd) {
        return "";
    }
}

package app.unichat.support;

import java.util.List;

/** What a computer answers {@link SystemLook}'s questions with, for tests. */
public final class SystemLookAnswers {
    private SystemLookAnswers() {}

    /** "Yes" in each system's words (more contrast, less motion, dark): a computer that asks for all of it. */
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

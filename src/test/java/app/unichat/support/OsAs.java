package app.unichat.support;

import java.util.function.Supplier;

/** Runs a test's question as if on another computer ({@code os.name}), then puts the real one back. */
final class OsAs {
    private OsAs() {}

    static <T> T on(String os, Supplier<T> question) {
        String was = System.getProperty("os.name");
        System.setProperty("os.name", os);
        try {
            return question.get();
        } finally {
            System.setProperty("os.name", was);
        }
    }
}

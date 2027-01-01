package app.unichat.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Every test sees a computer that asks for no particular look: never dark, more contrast or less motion, whatever the
 * computer running it says (a test that wants one sets it, as {@code SystemLookTest} does). CI's Windows (a Windows
 * Server, its animations off) reduced motion for every UI test: inline videos showed their play sign and never played,
 * and three tests waited to JUnit's limit, on every run (2026-12-31). Linux's runner, with no GNOME to ask, already saw this.
 * Set before each class too, so a class's {@code @BeforeAll} that draws is never what asks the computer first.
 */
public final class PlainLook implements BeforeAllCallback, BeforeEachCallback {
    /** What was asked since the last class or test began (its test checks the computer wasn't). */
    static final List<List<String>> ASKED = new CopyOnWriteArrayList<>();

    @Override public void beforeAll(ExtensionContext context) {
        plain();
    }

    @Override public void beforeEach(ExtensionContext context) {
        plain();
    }

    private static void plain() {
        ASKED.clear();
        SystemLook.probe(cmd -> {
            ASKED.add(cmd);
            return "";
        });
    }
}

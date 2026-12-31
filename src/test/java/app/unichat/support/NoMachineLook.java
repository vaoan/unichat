package app.unichat.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The computer running the tests never chooses how Unichat looks (registered for all, `META-INF/services`): before
 * each class and each test, {@link SystemLook} hears "no" to dark, more contrast and less motion, whatever the
 * machine says. GitHub's Windows runners have animations off ({@code MinAnimate} 0): every inline video there showed
 * its still play button instead of playing, and the tests waiting for it to play ran out of time. A test about the
 * computer's answers sets its own probe after this, as {@code SystemLookTest} does.
 */
public final class NoMachineLook implements BeforeAllCallback, BeforeEachCallback { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
    @Override
    public void beforeAll(ExtensionContext context) {
        SystemLook.probe(SystemLookAnswers::no);
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        SystemLook.probe(SystemLookAnswers::no);
    }
}

package app.unichat;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Every test starts with the core's real roles, as the app does ({@link CoreWiring}), but for the person's browsers
 * ({@link app.unichat.login.UnreadBrowsers}: a sign-in a test starts never reads their cookies nor asks their keychain):
 * a test that wants a fake one sets it in the test or its {@code @BeforeEach}, which run after this, and the next test
 * gets the real ones again.
 */
public final class RealCoreRoles implements BeforeEachCallback {
    @Override
    public void beforeEach(ExtensionContext context) {
        CoreWiring.useTheRealCore();
        app.unichat.ui.Theme.forget(); // the look a window of the test before applied isn't this test's
        app.unichat.api.Core.use(app.unichat.login.UnreadBrowsers.ROLE);
    }
}

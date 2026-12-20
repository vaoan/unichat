package app.unichat;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Every test starts with the core's real roles, as the app does ({@link CoreWiring}): a test that wants a fake one sets
 * it in the test or its {@code @BeforeEach}, which run after this, and the next test gets the real ones again.
 */
public final class RealCoreRoles implements BeforeEachCallback {
    @Override
    public void beforeEach(ExtensionContext context) {
        CoreWiring.useTheRealCore();
    }
}

package app.unichat.ui;

import app.unichat.api.Appearance;
import app.unichat.api.Preferences;

/** Looks as the core would tell a window, for tests that draw a part with a look applied as the window holds it. */
public final class TestLooks { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
    private TestLooks() {}

    /** Light, the usual sizes, nothing switched on but the network badges as {@code badges} says. */
    public static Appearance.Look plain(boolean badges) { return plain(badges, false); }

    /** {@link #plain(boolean)}, with the chat lists compact as {@code compact} says. */
    public static Appearance.Look plain(boolean badges, boolean compact) {
        Preferences.Mode system = Preferences.Mode.SYSTEM;
        return new Appearance.Look("es", Preferences.Theme.LIGHT, "#5B5BD6", 1.0, system, false, false, false, system, false, false, compact,
                badges, false, false, false, true);
    }
}

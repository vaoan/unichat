package app.unichat;

import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The core alone, in-process: what it follows of the person's choices. */
class CoreMainTest {
    /** The language chosen in a window alone is the core's setting: the core speaks it from then on (its toasts, notices). */
    @Test
    void theCoreSpeaksTheLanguageJustChosen() {
        Settings s = Settings.get();
        String before = s.language();
        java.util.Locale was = I18n.locale();
        Consumer<@Nullable String> following = CoreMain.followLanguage(s);
        try {
            s.set("ui.language", "es");
            assertEquals("es", I18n.locale().getLanguage());
            s.set("ui.language", "en");
            assertEquals("en", I18n.locale().getLanguage());
        } finally {
            s.removeListener(following);
            s.set("ui.language", before);
            I18n.use(was.toLanguageTag());
        }
    }
}

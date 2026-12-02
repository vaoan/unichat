package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import app.unichat.service.MockChatService;
import app.unichat.settings.Settings;
import javafx.application.Platform;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every page of Ajustes, at the usual text size and at 160 %: no option's name or help is cut, nor squeezed into a
 * column (a wide control beside it made "Color de acento" a syllable a line, and help texts a few words a line).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsLayoutUiTest {
    private static final List<String> PAGES = List.of("accounts", "profile", "appearance", "accessibility", "notifications", "privacy",
            "networks", "cloud", "speech", "ai", "gifs", "shortcuts", "about");

    @Test
    void noTextIsCutNorSqueezedOnAnyPage() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        MockChatService svc = new MockChatService();
        String scale = Settings.get().getString("ui.fontScale");
        List<String> bad = new ArrayList<>();
        // Something learned, so Escribir con IA shows its last change filled in (dates, traits, pending corrections).
        app.unichat.assist.WritingStyle style = app.unichat.assist.WritingStyle.get();
        style.forget();
        style.save("- frases cortas\n- ríe con jajaja");
        style.addCorrection("jajaja", "hahaha");
        new app.unichat.assist.StyleLearner(style, p -> "- frases cortas\n- ríe con hahaha, nunca con jajaja ni con emojis de risa").learn("!c", List.of());
        style.addCorrection("nos vemos mañana", "nos vemos");
        try {
            for (double fontScale : new double[] {1.0, 1.6}) {
                Settings.get().setFontScale(fontScale);
                Stage owner = FxWait.fx(() -> {
                    Stage o = new Stage();
                    o.setOpacity(0);
                    o.show();
                    SettingsWindow.show(o, svc, () -> { }, () -> { }, id -> { }, t -> { });
                    Theme.applyAll();
                    return o;
                });
                for (String page : PAGES) {
                    FxWait.onFx(() -> SettingsWindow.select(page));
                    FxWait.settled();
                    bad.addAll(FxWait.fx(() -> Squeezed.under(Present.of(SettingsWindow.current()).getScene().getRoot(), page + " @" + fontScale)));
                }
                FxWait.onFx(() -> {
                    Present.of(SettingsWindow.current()).close();
                    owner.close();
                });
            }
        } finally {
            Settings.get().set("ui.fontScale", scale);
            style.forget();
            svc.stop();
        }
        assertTrue(bad.isEmpty(), "cut or squeezed:\n" + String.join("\n", bad));
    }
}

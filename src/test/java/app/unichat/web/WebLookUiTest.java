package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import app.unichat.support.Speech;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.open;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The web window looks as the core says (the look role): what Apariencia and Accesibilidad choose, and the cloud brings. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebLookUiTest {
    private final MockChatService svc = new MockChatService();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.system(ZoneId.systemDefault()));
    private final Map<String, String> settings = Settings.get().portable();
    private final String language = I18n.locale().getLanguage();

    @AfterEach
    void clean() {
        Settings.get().replacePortable(settings, k -> false);
        I18n.use(language);
        Speech.systemVoice();
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    /** What the person did reached the core, and the look it makes is told (after the core's pause). */
    private void told(WebPage p) throws java.io.IOException, InterruptedException {
        settled(p);
        later.runAll();
    }

    @Test
    void appearanceChangesHowTheWindowLooks() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core, views, "appearance");
            String usual = Present.of(p.eval("String(parseFloat(getComputedStyle(document.documentElement).fontSize))"));
            p.click(item("appearance.theme") + " [data-option=DARK]");
            told(p);
            p.waitFor("document.documentElement.dataset.theme === 'DARK'");
            p.click(item("appearance.accent") + " [data-option='#E5484D']");
            told(p);
            p.waitFor("document.documentElement.style.getPropertyValue('--accent') === '#E5484D'");
            p.eval("(() => { const r = document.querySelector('[data-item=\"appearance.textSize\"] input'); r.value = '1.25';"
                    + " r.dispatchEvent(new Event('change', {bubbles: true})); })(); 0");
            told(p);
            p.waitFor("document.documentElement.style.fontSize === '125%'");
            assertEquals(1.25, Core.preferences().fontScale());
            double now = Double.parseDouble(Present.of(p.eval("String(parseFloat(getComputedStyle(document.documentElement).fontSize))")));
            assertEquals(1.25 * Double.parseDouble(usual), now, 0.01);
        }
    }

    @Test
    void accessibilityOptionsApplyAndTheVoiceIsTried() throws Exception {
        List<String> said = new CopyOnWriteArrayList<>();
        Speech.speakWith(said::add);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core, views, "accessibility");
            p.click(item("a11y.contrast") + " [data-option=ON]");
            told(p);
            p.waitFor("document.documentElement.dataset.contrast === 'ON'");
            if (Core.preferences().strongFocus()) p.click(item("a11y.focus") + " input"); // from off
            p.click(item("a11y.focus") + " input");
            told(p);
            p.waitFor("document.documentElement.dataset.focus === 'on'");
            p.click(item("a11y.testVoice") + " button");
            settled(p);
            assertEquals(List.of(I18n.t("settings.a11y.testVoiceSample")), said);
        }
    }

    @Test
    void aNewLanguageRedrawsEveryTextInIt() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core, views, "appearance");
            WebSettingsSteps.markPage(p);
            p.click(item("appearance.language") + " [data-option=en]");
            told(p);
            WebSettingsSteps.untilReloaded(p, "document.documentElement.lang === 'en' && document.querySelector('.settings-nav button')?.textContent === "
                    + WebSteps.quoted(I18n.t("settings.nav.accounts")));
            assertEquals("en", I18n.locale().getLanguage());
        }
    }

    @Test
    void aSettingFromTheCloudChangesTheLook() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSteps.ready(p, core);
            Map<String, String> remote = new java.util.LinkedHashMap<>(settings);
            remote.put("ui.theme", "LIGHT");
            Settings.get().replacePortable(remote, k -> false); // another computer's, through the cloud
            later.runAll();
            p.waitFor("document.documentElement.dataset.theme === 'LIGHT'");
        }
    }
}

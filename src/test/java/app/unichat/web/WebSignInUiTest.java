package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static app.unichat.web.WebSteps.page;
import static app.unichat.web.WebSteps.quoted;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window signs in as the core says: its first screen, the picker and each network's way in. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebSignInUiTest {
    @AfterEach
    void clean() {
        Settings.get().clearSession();
    }

    @Test
    void theFirstScreenSaysWhatTheCoreSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page(core));
            p.waitFor("document.getElementById('own-server') !== null && document.documentElement.dataset.calls === '0'");
            assertEquals("0", p.eval("String(document.querySelectorAll('#own-server [required]').length)"));
            p.click("#own-server button[type=submit]");
            p.waitFor("document.getElementById('error')?.textContent === " + quoted(I18n.t("login.fillAll")));
            assertEquals(I18n.t("login.help.address"), p.eval("document.getElementById('help').getAttribute('href')"));
            assertTrue(String.valueOf(p.eval("document.getElementById('help').getAttribute('rel')")).contains("noopener"));
            assertEquals(I18n.t("login.noServerHelp"), p.text("#help"));
        }
    }
}

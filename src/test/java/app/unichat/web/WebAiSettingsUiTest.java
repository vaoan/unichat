package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.AiPreferences;
import app.unichat.api.Core;
import app.unichat.api.FixMode;
import app.unichat.assist.WritingStyle;
import app.unichat.service.FakeAi;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.Later;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ajustes → Escribir con IA in the web window: every setting, the folder through the core's picker, what it learned. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebAiSettingsUiTest {
    @TempDir
    Path home;
    private final MockChatService svc = new MockChatService();
    /** Every change told at once, on a thread of its own. */
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
    private final AiPreferences aiBefore = Core.ai();
    private final String homeBefore = System.getProperty("user.home");
    private final FakeAi ai = new FakeAi();
    private final WritingStyle style = WritingStyle.get();

    @BeforeEach
    void fakes() throws IOException {
        Core.use(ai);
        Core.use(style);
        style.forget();
        System.setProperty("user.home", home.toRealPath().toString());
    }

    @AfterEach
    void back() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Core.use(aiBefore);
        style.forget();
        System.setProperty("user.home", homeBefore);
    }

    private static String option(String id, String option) { return item(id) + " [data-option=" + quoted(option) + "]"; }

    @Test
    void everyAiSettingWorksFromTheWebWindow() throws Exception {
        Path notes = Files.createDirectories(home.toRealPath().resolve("Notes"));
        style.save("- writes short");
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "ai");
            p.click(option("ai.program", "codex"));
            p.click(option("ai.fixMode", "BEFORE"));
            p.type(item("ai.instructions") + " textarea", "Be brief.");
            settled(p);
            assertEquals("codex", ai.program());
            assertEquals(FixMode.BEFORE, ai.fixMode());
            assertEquals("Be brief.", ai.instructions());

            p.click(option("ai.folder", "browse"));
            p.waitFor(itemQuery("folder.open.Notes") + " !== null");
            p.click(item("folder.open.Notes") + " button");
            p.waitFor(itemQuery("folder.where") + "?.textContent.includes('Notes')");
            p.click(item("folder.choose") + " button");
            p.waitFor(itemQuery("ai.folder.remove") + " !== null");
            assertEquals(notes, ai.folder());

            var _ = p.eval("(() => { const r = " + itemQuery("ai.readyVolume") + ".querySelector('input');"
                    + " r.value = '40'; r.dispatchEvent(new Event('change', {bubbles: true})); return 0; })()");
            settled(p);
            assertEquals(40, ai.readyVolume());
            int before = ai.played();
            p.click(item("ai.tryIt") + " button");
            settled(p);
            assertEquals(before + 1, ai.played(), "\"Try it\" plays");

            p.eval(itemQuery("ai.learned") + ".querySelector('textarea').value = ''; 0");
            p.type(item("ai.learned") + " textarea", "- writes long");
            settled(p);
            assertEquals("- writes long", style.text());
            p.eval("document.activeElement.blur(); 0");
            p.click(item("ai.forget") + " button");
            p.waitFor(itemQuery("ai.learned") + ".querySelector('textarea').value === ''");
            assertEquals("", style.text());
        }
    }
}

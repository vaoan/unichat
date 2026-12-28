package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.AppLogs;
import app.unichat.api.AppUpdates;
import app.unichat.api.Core;
import app.unichat.api.GifSearching;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SpeechEngine;
import app.unichat.api.SpeechModel;
import app.unichat.api.SpeechSettings;
import app.unichat.api.UpdateCheck;
import app.unichat.service.FakeGifs;
import app.unichat.service.FakeLogs;
import app.unichat.service.FakeSpeech;
import app.unichat.service.FakeUpdates;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ErrorReport;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import app.unichat.support.Opening;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.concurrent.CompletableFuture;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Privacy, About, Speech and GIFs in the web window: the core's pages, set through it, with what each button starts. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebSettingsPagesUiTest {
    @TempDir
    Path dir;
    private final MockChatService svc = new MockChatService();
    /** Every change told at once, on a thread of its own: the page shows what the core does without a wait. */
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
    private final Preferences prefsBefore = Core.preferences();
    private final AppLogs logsBefore = Core.logs();
    private final AppUpdates updatesBefore = Core.updates();
    private final SpeechSettings speechBefore = Core.speech();
    private final GifSearching gifsBefore = Core.gifs();
    private final Opening.Opener openerBefore = Opening.opener();
    private final FakeUpdates updates = new FakeUpdates();

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(updates);
    }

    @AfterEach
    void back() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Core.use(prefsBefore);
        Core.use(logsBefore);
        Core.use(updatesBefore);
        Core.use(speechBefore);
        Core.use(gifsBefore);
        Opening.openWith(openerBefore);
    }

    private static String option(String id, String option) { return item(id) + " [data-option=" + quoted(option) + "]"; }

    private static String labelIs(String id, String label) {
        return itemQuery(id) + "?.textContent.includes(" + quoted(label) + ")";
    }

    @Test
    void privacyChoicesLogsAndUpdates() throws Exception {
        FakeLogs logs = new FakeLogs();
        Core.use(logs);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "privacy");
            assertEquals("1 GB", p.text(option("privacy.media", "1024")));
            p.click(option("privacy.media", "1024"));
            p.click(item("privacy.checkUpdates") + " input");
            settled(p);
            assertEquals(1024, Core.preferences().mediaCacheMb());
            assertFalse(Core.preferences().checkUpdates());
            assertEquals(1, updates.settingChanges(), "the updates hear the setting");
            p.click(item("privacy.clearLogs") + " button");
            logs.clearing().get();
            p.waitFor(labelIs("privacy.clearLogs", I18n.t("settings.privacy.clearing")) + " && " + itemQuery("privacy.clearLogs")
                    + ".querySelector('button').disabled");
            logs.letClear();
            p.waitFor(labelIs("privacy.clearLogs", I18n.t("settings.privacy.cleared")));
        }
    }

    @Test
    void aboutChecksForUpdatesOpensTheLogsAndCopiesTheReport() throws Exception {
        Path logs = Core.preferences().dir().resolve("logs");
        Path log = logs.resolve("unichat.log");
        Files.createDirectories(logs);
        Files.writeString(log, "2026-12-23 10:00:00 WARN something went wrong\n");
        CompletableFuture<Path> opened = new CompletableFuture<>();
        Opening.openWith(opened::complete);
        updates.answer(CompletableFuture.completedFuture(new UpdateCheck(UpdateCheck.Outcome.NEWER, FakeUpdates.RELEASE)));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "about");
            // what the window hands the clipboard (headless Chrome's own clipboard needs the page focused)
            var _ = p.eval("navigator.clipboard.writeText = text => { window.copied = text; return Promise.resolve(); }; 0");
            p.click(item("about.check") + " button");
            p.waitFor(itemQuery("about.download") + "?.querySelector('a')?.getAttribute('href') === " + quoted(FakeUpdates.RELEASE.url()));
            p.click(item("about.openLogs") + " button");
            assertEquals(Core.preferences().dir().resolve("logs"), opened.get(), "the core opens its own logs folder");
            p.click(item("about.copyReport") + " button");
            p.waitFor("window.copied === " + quoted(ErrorReport.of(log)));
            p.waitFor(labelIs("about.copyReport", I18n.t("settings.about.copied")));
        }
    }

    @Test
    void speechIsSetFromTheWebWindow() throws Exception {
        FakeSpeech speech = new FakeSpeech();
        Core.use(speech);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "speech");
            p.click(option("speech.engine", "CUSTOM"));
            p.click(option("speech.model", "SMALL"));
            settled(p);
            assertEquals(SpeechEngine.CUSTOM, speech.engine());
            assertEquals(SpeechModel.SMALL, speech.model());
            // The command is a program the core runs: set only from a window on this disk, never from a page.
            p.waitFor("document.querySelector(" + quoted(item("speech.command") + " input") + ") === null");
            p.waitFor(itemQuery("speech.model") + ".querySelector('.help').textContent === " + quoted(I18n.t("settings.speech.downloaded")));
        }
    }

    @Test
    void gifProvidersAreTurnedOnWithTheirKeys() throws Exception {
        Core.use(new FakeGifs());
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "gifs");
            assertEquals(FakeGifs.KLIPY.keyUrl(), p.eval(itemQuery("gifs.klipy.getKey") + ".querySelector('a').getAttribute('href')"));
            p.click(item("gifs.klipy.on") + " input");
            p.type(item("gifs.klipy.key") + " input", "key-typed");
            settled(p);
            assertEquals("true", Core.preferences().getString("gif.klipy.enabled", "false"));
            assertEquals("key-typed", Core.preferences().getString("gif.klipy.key", ""));
            p.waitFor(itemQuery("gifs.klipy.key") + ".querySelector('.help')?.textContent === " + quoted(I18n.t("settings.gifs.keySaved")));
            assertEquals("key-typed", p.eval(itemQuery("gifs.klipy.key") + ".querySelector('input').value"), "what's typed stays while typing");
            p.eval("document.activeElement.blur(); 0");
            p.click(item("gifs.klipy.removeKey") + " button");
            p.waitFor(itemQuery("gifs.klipy.removeKey") + " === null && " + itemQuery("gifs.klipy.key") + ".querySelector('input').value === ''");
            assertEquals("", Core.preferences().getString("gif.klipy.key", ""));
        }
    }
}

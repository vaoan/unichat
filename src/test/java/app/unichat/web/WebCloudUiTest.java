package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeCloudAccounts;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Nube in the web window: connecting, what syncs, a round now, disconnecting. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebCloudUiTest {
    @TempDir
    Path dir;
    private final MockChatService svc = new MockChatService();
    /** Every change told at once, on a thread of its own. */
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
    private final Preferences prefsBefore = Core.preferences();
    private final CloudAccounts accountsBefore = Core.cloudAccounts();
    private final FakeCloudAccounts accounts = new FakeCloudAccounts();
    private final FakeCloud cloud = new FakeCloud();

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(accounts);
    }

    @AfterEach
    void back() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Core.use(prefsBefore);
        Core.use(accountsBefore);
    }

    private void open(WebPage p, CoreAlone core) throws java.io.IOException, InterruptedException {
        views.useSession(new FakeSession(cloud)); // the demo's session has no cloud: this one has
        WebSettingsSteps.open(p, core, views, "cloud");
    }

    private static String option(String id, String option) { return item(id) + " [data-option=" + quoted(option) + "]"; }

    /**
     * A page read the core answered before it heard the secret, landing once the focus left it, never empties what was
     * typed: the full run once lost it so (the core's changes told on threads of their own). Staged: that read's answer
     * is held in the page until the secret's every key has reached the core.
     */
    @Test
    void aSecretTypedOutlivesAReadFromBeforeIt() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(option("cloud.service", "OTHER"));
            p.waitFor(itemQuery("cloud.url") + " !== null");
            settled(p);
            p.eval("""
                    (() => {
                      const real = window.fetch;
                      window.heldReads = [];
                      window.fetch = (url, o) => {
                        const answer = real(url, o);
                        if (!window.holding || !String(o?.body ?? '').includes('"method":"page"')) return answer;
                        return answer.then(r => new Promise(go => window.heldReads.push(() => go(r))));
                      };
                      window.holding = true;
                    })()""");
            cloud.status(cloud.status()); // the core tells the page its settings changed: a read it answers now, held
            p.waitFor("window.heldReads.length > 0");
            p.eval("window.holding = false");
            p.type(item("cloud.secret") + " input", "s3cret");
            p.click(item("cloud.user") + " input"); // the focus leaves the secret
            p.eval("window.heldReads.forEach(go => go()); window.heldReads = []"); // the read from before lands now
            settled(p);
            assertEquals("s3cret", p.eval(itemQuery("cloud.secret") + ".querySelector('input').value"),
                    "an answer from before the secret was heard doesn't empty it");
        }
    }

    /** A secret the core refuses isn't kept as if it were held: once the focus leaves, the field says what the core holds. */
    @Test
    void aSecretTheCoreRefusesIsNotKept() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(option("cloud.service", "OTHER"));
            p.waitFor(itemQuery("cloud.url") + " !== null");
            settled(p);
            p.type(item("cloud.secret") + " input", "x".repeat(2000)); // longer than any secret the core takes
            settled(p);
            p.click(item("cloud.user") + " input"); // the focus leaves the secret
            settled(p);
            assertEquals("", p.eval(itemQuery("cloud.secret") + ".querySelector('input').value"), "the core holds nothing");
        }
    }

    /**
     * A secret the core empties after taking it is shown empty, even when the page never drew it held in between:
     * here every read the page gets says the secret holds nothing, as a core that let go of it at once would.
     */
    @Test
    void aSecretTheCoreLaterEmptiesShowsEmpty() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(option("cloud.service", "OTHER"));
            p.waitFor(itemQuery("cloud.url") + " !== null");
            settled(p);
            p.eval("""
                    (() => {
                      const real = window.fetch;
                      const emptied = v => { if (Array.isArray(v)) v.forEach(emptied); else if (v && typeof v === 'object') {
                        if (v.id === 'cloud.secret') v.value = ''; Object.values(v).forEach(emptied); } };
                      window.fetch = async (url, o) => {
                        const r = await real(url, o);
                        if (!String(o?.body ?? '').includes('"method":"page"')) return r;
                        const answer = await r.json();
                        emptied(answer);
                        return new Response(JSON.stringify(answer), {status: r.status, headers: r.headers});
                      };
                    })()""");
            p.type(item("cloud.secret") + " input", "s3cret");
            settled(p);
            p.click(item("cloud.user") + " input"); // the focus leaves the secret
            settled(p);
            assertEquals("", p.eval(itemQuery("cloud.secret") + ".querySelector('input').value"), "the core holds nothing now");
        }
    }

    @Test
    void theCloudIsConnectedFromTheWebWindow() throws Exception {
        accounts.answer(CompletableFuture.completedFuture(new CloudAccounts.Connected(CloudService.OTHER, "ana")));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(option("cloud.service", "OTHER"));
            p.waitFor(itemQuery("cloud.url") + " !== null");
            p.type(item("cloud.url") + " input", "https://dav.example/");
            p.type(item("cloud.secret") + " input", "s3cret");
            p.type(item("cloud.user") + " input", "ana"); // the focus left the secret, and each key is told and drawn again
            settled(p);
            assertEquals("s3cret", p.eval(itemQuery("cloud.secret") + ".querySelector('input').value"),
                    "held by the core: a refresh never empties what was typed");
            p.click(item("cloud.connect") + " button");
            p.waitFor(itemQuery("cloud.as") + " !== null");
            assertEquals(List.of("OTHER https://dav.example/ ana s3cret"), accounts.tries());
            assertEquals("null", p.eval("String(" + itemQuery("cloud.secret") + ")"), "the secret's field went with the form");
            assertEquals(List.of("sync"), cloud.asked());
        }
    }

    @Test
    void whatSyncsIsChosenAndARoundIsRun() throws Exception {
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(item("cloud.media") + " input");
            settled(p);
            assertTrue(accounts.media());
            p.click(item("cloud.syncNow") + " button");
            settled(p);
            assertEquals(List.of("sync"), cloud.asked());
            CloudSync.Status going = new CloudSync.Status(true, null, null, 0, 0,
                    new CloudSync.Activity(CloudSync.Step.UPLOADING, 1, 2, "a.jpg", 0, 10, 0), 0, null, 0, null,
                    CloudSync.VaultState.NONE, CloudSync.Moving.NONE, null);
            cloud.status(going);
            p.waitFor(itemQuery("cloud.syncNow") + ".querySelector('button').disabled");
            p.waitFor(itemQuery("cloud.progress") + " !== null");
            cloud.status(new CloudSync.Status(true, java.time.Instant.now(), null, 1, 0));
            cloud.roundDone();
            p.waitFor("!" + itemQuery("cloud.syncNow") + ".querySelector('button').disabled");
            assertEquals(I18n.t("settings.cloud.ok"), p.eval(itemQuery("cloud.status") + ".textContent.split(' · ')[0]"));
        }
    }

    @Test
    void disconnectingLeavesTheAccount() throws Exception {
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            open(p, core);
            p.click(item("cloud.disconnect") + " button");
            p.waitFor(itemQuery("cloud.service") + " !== null");
            assertNull(accounts.saved());
        }
    }
}

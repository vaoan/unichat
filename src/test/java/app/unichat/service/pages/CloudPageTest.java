package app.unichat.service.pages;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.service.CloudTexts;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeCloudAccounts;
import app.unichat.service.FakeSession;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import app.unichat.support.Opening;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Nube, as the core draws it for any window: connecting, the status, a round now, what syncs. */
class CloudPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final CloudAccounts accountsBefore = Core.cloudAccounts();
    private final Opening.Browser browserBefore = Opening.browser();
    private final FakeCloudAccounts accounts = new FakeCloudAccounts();
    private final FakeCloud cloud = new FakeCloud();
    private final List<String> opened = new CopyOnWriteArrayList<>();
    private final CloudPage page = new CloudPage();
    private Context c = Contexts.of(new MockChatService(), new FakeSession(cloud), () -> { });

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(accounts);
        Opening.browseWith(uri -> opened.add(uri.toString()));
    }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(accountsBefore);
        Opening.browseWith(browserBefore);
    }

    private Drawn draw() { return page.draw(c); }

    /** The addresses opened, once AWT's thread has run what was handed to it before. */
    private List<String> opened() throws InterruptedException, java.lang.reflect.InvocationTargetException {
        java.awt.EventQueue.invokeAndWait(() -> { });
        return opened;
    }

    @Test
    void withoutACloudItSaysSo() {
        c = Contexts.of(new MockChatService(), new FakeSession(), () -> { });
        assertEquals(I18n.t("settings.cloud.unavailable"), draw().item("cloud.unavailable").label());
    }

    @Test
    void connectingTriesFirstAndKeepsOnlyWhatAnswers() throws Exception {
        draw().set("cloud.service", "OTHER");
        draw().press("cloud.connect", "").get();
        assertEquals(I18n.t("settings.cloud.missing"), draw().item("cloud.said").label());
        draw().set("cloud.url", "https://dav.example/");
        draw().set("cloud.user", "ana");
        draw().set("cloud.secret", "s3cret");
        accounts.answer(CompletableFuture.failedFuture(new java.io.IOException("401")));
        draw().press("cloud.connect", "").get();
        assertEquals(List.of("OTHER https://dav.example/ ana s3cret"), accounts.tries());
        assertEquals(I18n.t("settings.cloud.failed", "401"), draw().item("cloud.said").label());
        assertTrue(draw().has("cloud.connect"), "the form stays");

        accounts.answer(CompletableFuture.completedFuture(new CloudAccounts.Connected(CloudService.OTHER, "ana")));
        draw().press("cloud.connect", "").get();
        assertEquals(List.of(I18n.t("settings.cloud.connected", I18n.t("settings.cloud.service.OTHER"))), Contexts.TOASTS);
        assertEquals(I18n.t("settings.cloud.as", I18n.t("settings.cloud.service.OTHER"), "ana"), draw().item("cloud.as").label());
        assertEquals(List.of("sync"), cloud.asked(), "a first round once connected");
    }

    @Test
    void aBrowserSignInOpensTheAddressAndSaysItIsWaiting() throws Exception {
        accounts.appKeys(true);
        draw().press("cloud.signIn", "").get();
        assertEquals(List.of(FakeCloudAccounts.SIGN_IN.toString()), opened());
        assertEquals(I18n.t("settings.cloud.inBrowser"), draw().item("cloud.said").label());
        assertFalse(draw().item("cloud.signIn").enabled(), "one at a time");
        accounts.browserBack();
        assertEquals(I18n.t("settings.cloud.trying"), draw().item("cloud.said").label());
        page.left("w");
        assertTrue(draw().item("cloud.signIn").enabled(), "leaving the page cancelled it");
        assertEquals("", draw().has("cloud.said") ? draw().item("cloud.said").label() : "");

        accounts.portBusy(true);
        draw().press("cloud.signIn", "").get();
        assertEquals(I18n.t("settings.cloud.portBusy", accounts.port()), draw().item("cloud.said").label());
    }

    /** What a window typed (an address, a password, an app key) stays no longer than the page. */
    @Test
    void leavingThePageForgetsWhatWasTyped() {
        draw().set("cloud.service", "OTHER");
        draw().set("cloud.user", "ana");
        draw().set("cloud.secret", "s3cret");
        assertEquals("ana", draw().item("cloud.user").value());
        page.left("w");
        assertEquals("PCLOUD", draw().item("cloud.service").value(), "the form starts afresh");
        draw().set("cloud.service", "OTHER");
        assertEquals("", draw().item("cloud.user").value(), "gone with the page");
    }

    /** Another account connected after one disconnected: its vault is read afresh, never shown from the last one's. */
    @Test
    void anotherAccountsVaultIsReadAfresh() {
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        cloud.vaultViews(() -> {
            reads.incrementAndGet();
            return CompletableFuture.completedFuture(app.unichat.api.VaultView.NONE);
        });
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        draw();
        draw();
        assertEquals(1, reads.get(), "read once, while nothing changed");
        accounts.saved(null);
        draw();
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "otra@example.org"));
        draw();
        assertEquals(2, reads.get(), "the other account's own vault");
    }

    @Test
    void withoutTheAppsKeyThePersonsKeyIsAskedAndItsPageLinked() throws Exception {
        assertEquals(Kind.SECRET, draw().item("cloud.appKey").kind());
        assertFalse(draw().has("cloud.keyPage"), "pCloud's page is only in the help");
        draw().press("cloud.signIn", "").get();
        assertEquals(I18n.t("settings.cloud.noAppKey.PCLOUD"), draw().item("cloud.said").label());
        assertEquals(List.of(), opened());

        draw().set("cloud.service", "DROPBOX");
        assertEquals(FakeCloudAccounts.KEY_PAGE, draw().item("cloud.keyPage").detail());
        draw().press("cloud.signIn", "").get();
        assertEquals(List.of(FakeCloudAccounts.KEY_PAGE), opened(), "the page where the key is made opens");

        draw().set("cloud.appKey", " mine ");
        draw().press("cloud.signIn", "").get();
        assertEquals("mine", Core.preferences().getString("cloud.dropboxAppKey", ""));
        assertEquals("DROPBOX key mine", accounts.tries().getLast());
    }

    @Test
    void theStatusIsTheCloudsInWords() {
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        Instant at = Instant.parse("2026-12-23T10:00:00Z");
        c = new Context(c.svc(), c.window(), c.place(), c.toast(), c.session(), c.later(), Clock.fixed(at, ZoneOffset.UTC),
                c.steps(), c.changed(), true);
        CloudSync.Status s = new CloudSync.Status(true, at, null, 3, 1,
                new CloudSync.Activity(CloudSync.Step.UPLOADING, 1, 4, "a.jpg", 0, 10, 0), 0, null, 0, null,
                CloudSync.VaultState.NONE, CloudSync.Moving.NONE, null);
        cloud.status(s);
        Drawn d = draw();
        assertEquals(CloudTexts.status(s, c.clock()), d.item("cloud.status").label());
        assertEquals("0.25", d.item("cloud.progress").value());
    }

    @Test
    void syncAndVerifyRunAndAreOffMeanwhile() throws Exception {
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        draw().press("cloud.syncNow", "").get();
        draw().press("cloud.verifyNow", "").get();
        assertEquals(List.of("sync", "verify"), cloud.asked());
        cloud.status(new CloudSync.Status(true, null, null, 0, 0,
                new CloudSync.Activity(CloudSync.Step.SETTINGS, 0, 0, null, 0, 0, 0), 0, null, 0, null,
                CloudSync.VaultState.NONE, CloudSync.Moving.NONE, null));
        assertFalse(draw().item("cloud.syncNow").enabled());
        assertFalse(draw().item("cloud.verifyNow").enabled());
        draw().set("cloud.media", "true");
        assertTrue(accounts.media());
        draw().press("cloud.disconnect", "").get();
        assertTrue(draw().has("cloud.service"), "disconnected: the form again");
    }

    @Test
    void theCloudIsHeardOnlyWhileAWindowShowsIt() throws Exception {
        MockChatService svc = new MockChatService();
        ManualLater later = new ManualLater();
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.systemUTC());
        try {
            views.useSession(new FakeSession(cloud));
            var w = views.settings("w");
            w.onChanged(() -> { });
            w.show("cloud");
            assertEquals(1, cloud.listening(), "shown: heard");
            w.show("privacy");
            assertEquals(0, cloud.listening(), "the last window left it");
            w.show("cloud");
            assertEquals(1, cloud.listening());
            w.onChanged(null);
            assertEquals(0, cloud.listening(), "the window stopped listening");
        } finally {
            WindowViews.forget(svc);
        }
        assertEquals(0, cloud.listening(), "the session ended");
    }

    @Test
    void thePasskeyProbeIsThereOnlyWhenAskedForAndSaysWhatItFound() throws Exception {
        accounts.saved(new CloudAccounts.Connected(CloudService.PCLOUD, "ana@example.org"));
        assertFalse(draw().has("vault.passkey"), "not asked for");
        app.unichat.api.PasskeyProbing probeBefore = Core.passkeyProbe();
        CompletableFuture<Void> running = new CompletableFuture<>();
        Core.use(new app.unichat.api.PasskeyProbing() {
            @Override public boolean asked() { return true; }

            @Override public Path file() { return dir.resolve("probe.html"); }

            @Override public CompletableFuture<Void> run(java.util.function.Consumer<java.net.URI> browser,
                                                         java.util.function.Consumer<String> told) {
                browser.accept(java.net.URI.create("http://127.0.0.1:1/probe"));
                told.accept("encontrada");
                return running;
            }
        });
        try {
            draw().press("vault.passkey", "").get();
            assertEquals(List.of("http://127.0.0.1:1/probe"), opened());
            assertEquals("encontrada", draw().item("vault.passkey.said").label());
            Context other = new Context(c.svc(), "w2", c.place(), c.toast(), c.session(), c.later(), c.clock(), new Steps(),
                    c.changed(), true);
            assertFalse(page.draw(other).has("vault.passkey.said"), "what it found is said to the window that asked");
            running.completeExceptionally(new java.io.IOException("se cerró"));
            assertEquals("se cerró", draw().item("vault.passkey.said").label());
        } finally {
            Core.use(probeBefore);
        }
    }
}

package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ManualLater;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings window over the core's pages: what it draws again when the core says something changed. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsWindowUiTest {
    private final MockChatService svc = new MockChatService();
    private final ManualLater later = new ManualLater();
    private final boolean preview = app.unichat.settings.Settings.get().notificationPreview();
    private @Nullable Stage owner;

    @BeforeAll
    static void toolkit() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage s = SettingsWindow.current();
            if (s != null) s.close();
            if (owner != null) owner.close();
        });
        app.unichat.settings.Settings.get().setNotificationPreview(preview);
        WindowViews.forget(svc);
    }

    @SuppressWarnings("NullAway.Init") // open() sets it, each test opens first
    private app.unichat.api.WindowRoles roles;

    private void open(String page) throws InterruptedException {
        open(page, null);
    }

    /** Opens on {@code page} of the core's views, as the app does, or on {@code sheet} when given. */
    private void open(String page, app.unichat.api.WindowState.@Nullable Sheet sheet) throws InterruptedException {
        open(page, sheet, null);
    }

    /** The same, the core's pages {@code book}'s when given. */
    private void open(String page, app.unichat.api.WindowState.@Nullable Sheet sheet,
                      app.unichat.service.pages.@Nullable Book book) throws InterruptedException {
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.system(ZoneId.systemDefault()));
        if (book != null) app.unichat.service.OwnPages.use(views, book);
        roles = views.roles("test-window");
        roles.signIns().canEmbedSites(true); // as the Java window says when it is made (MainView)
        if (sheet != null) roles.place().showSheet(sheet);
        FxWait.onFx(() -> {
            Stage o = new Stage();
            o.setOpacity(0);
            o.show();
            owner = o;
            SettingsWindow.show(o, roles, id -> { });
            if (sheet == null) SettingsWindow.select(page);
        });
        FxWait.settled();
    }

    private static String heading() throws InterruptedException {
        FxWait.settled(); // the sign-in's pane drawn: its title is in a scroll pane's skin
        return FxWait.fx(() -> ((javafx.scene.control.Labeled) Present.of(Present.of(SettingsWindow.signInPage()).lookup(".sheet-title"))).getText());
    }

    private static Node centre() {
        return Present.of(((BorderPane) ((BorderPane) Present.of(SettingsWindow.current()).getScene().getRoot()).getCenter()).getCenter());
    }

    /** A page this window still builds itself is never built again on a change: what's typed in it would go. */
    @Test
    void aPageStillBuiltHereStaysOnAChange() throws Exception {
        open("", new app.unichat.api.WindowState.Sheet(app.unichat.api.WindowState.Sheet.Kind.SETTINGS, null, SettingsWindow.OWN));
        Node before = FxWait.fx(SettingsWindowUiTest::centre);
        app.unichat.settings.Settings.get().setNotificationPreview(!preview);
        later.runAll(); // the core's pause before it tells
        FxWait.settled();
        assertSame(before, FxWait.fx(SettingsWindowUiTest::centre));
    }

    /** Closed, the window's page leaves its scene (a closed stage keeps it): a recovery code copied goes off the clipboard. */
    @Test
    void closingTheWindowTakesItsPageOffTheScene() throws Exception {
        open("notifications");
        Node page = FxWait.fx(SettingsWindowUiTest::centre);
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        FxWait.settled();
        assertTrue(FxWait.fx(() -> page.getScene() == null), "CodeActions takes the code off the clipboard as its box leaves the scene");
        assertEquals(app.unichat.api.WindowState.Sheet.NONE, roles.place().place().sheet(), "and the core's settings are left");
    }

    /** Minimised and back, the window keeps its page (a sign-in waiting in the browser goes on); closed, it leaves it once. */
    @Test
    void minimisedTheWindowKeepsItsPageAndClosedItLeavesIt() throws Exception {
        java.util.List<String> left = new java.util.concurrent.CopyOnWriteArrayList<>();
        open("kept", new app.unichat.api.WindowState.Sheet(app.unichat.api.WindowState.Sheet.Kind.SETTINGS, null, "kept"),
                new app.unichat.service.pages.Book(java.util.List.of(new app.unichat.service.pages.PageMaker() {
            @Override public String id() { return "kept"; }

            @Override public String titleKey() { return "settings.title"; }

            @Override public boolean listed() { return true; }

            @Override public void left(String window) { left.add(window); }

            @Override
            public app.unichat.service.pages.Drawn draw(app.unichat.service.pages.Context c) {
                return new app.unichat.service.pages.Form("kept", "Kept").text("kept.line", "Waiting", "",
                        app.unichat.api.SettingsPages.Tone.PLAIN).done();
            }
        })));
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).setIconified(true));
        FxWait.settled();
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).setIconified(false));
        FxWait.settled();
        assertEquals(java.util.List.of(), left, "minimised: still on the page");
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        FxWait.settled();
        assertEquals(java.util.List.of("test-window"), left, "closed: left, once");
    }

    /** A page is named by its id alone: the start of its shown title, which changes with the language, is no page. */
    @Test
    void aPageIsChosenByItsIdNeverByItsTitle() throws Exception {
        open("notifications");
        String about = FxWait.fx(() -> roles.settings().nav().stream().filter(n -> n.id().equals("about")).findFirst().orElseThrow().title());
        boolean refused = FxWait.fx(() -> {
            try {
                SettingsWindow.select(about);
                return false;
            } catch (IllegalArgumentException e) {
                return true;
            }
        });
        assertTrue(refused, "a title is refused by the core");
        assertEquals("notifications", SettingsWindow.currentPage());
        FxWait.onFx(() -> SettingsWindow.select("about"));
        assertEquals("about", SettingsWindow.currentPage(), "its id shows it");
    }

    /** With no settings page placed, the window opens on the core's first page, whichever it is: it names none itself. */
    @Test
    void withNoPagePlacedItOpensOnTheCoresFirst() throws Exception {
        open("", app.unichat.api.WindowState.Sheet.NONE, new app.unichat.service.pages.Book(java.util.List.of(line("first"), line("second"))));
        assertEquals("first", SettingsWindow.currentPage());
    }

    /** A chat's options over the window are no page of the settings window's: opened then, it shows the core's first. */
    @Test
    void overAChatsOptionsItOpensOnTheCoresFirstAndLeavesThemAlone() throws Exception {
        open("", new app.unichat.api.WindowState.Sheet(app.unichat.api.WindowState.Sheet.Kind.SETTINGS, null,
                app.unichat.api.SettingsPages.CHAT));
        assertEquals(app.unichat.service.pages.Book.ACCOUNTS, SettingsWindow.currentPage());
        assertFalse(SettingsWindow.draws(new app.unichat.api.WindowState.Sheet(app.unichat.api.WindowState.Sheet.Kind.SETTINGS, null,
                app.unichat.api.SettingsPages.CHAT)));
    }

    /** A listed page of one line. */
    private static app.unichat.service.pages.PageMaker line(String id) {
        return new app.unichat.service.pages.PageMaker() {
            @Override public String id() { return id; }

            @Override public String titleKey() { return "settings.title"; }

            @Override public boolean listed() { return true; }

            @Override
            public app.unichat.service.pages.Drawn draw(app.unichat.service.pages.Context c) {
                return new app.unichat.service.pages.Form(id, id).text(id + ".line", id, "", app.unichat.api.SettingsPages.Tone.PLAIN).done();
            }
        };
    }

    /** A page of the core's shows a change made elsewhere, on the same controls. */
    @Test
    void aCorePageShowsAChangeFromElsewhere() throws Exception {
        app.unichat.settings.Settings.get().setNotificationPreview(true);
        open("notifications");
        Node before = FxWait.fx(SettingsWindowUiTest::centre);
        app.unichat.settings.Settings.get().setNotificationPreview(false);
        later.runAll();
        FxWait.settled();
        FxWait.onFx(() -> {
            assertSame(before, centre());
            CheckBox shown = (CheckBox) ((ScrollPane) centre()).getContent().lookupAll(".switch").stream()
                    .filter(n -> "notifications.preview".equals(n.getProperties().get("settings-item"))).findFirst().orElseThrow();
            assertFalse(shown.isSelected());
        });
        assertEquals("notifications", SettingsWindow.currentPage());
    }

    /** Perfil is the core's: who, where and "log out" as a danger button; the window goes with the session. */
    @Test
    void theProfileIsTheCoresAndTheWindowGoesWithTheSession() throws Exception {
        open("profile");
        FxWait.onFx(() -> {
            javafx.scene.control.Button out = (javafx.scene.control.Button) ((ScrollPane) centre()).getContent().lookupAll(".button").stream()
                    .filter(n -> "profile.logout".equals(n.getProperties().get("settings-item"))).findFirst().orElseThrow();
            assertTrue(out.getStyleClass().contains("danger-button"));
            SettingsWindow.close();
        });
        assertNull(SettingsWindow.current(), "signed out: closed");
    }

    /** Adding an account, asked of the core, shows this window's sign-in: the networks, or the one asked for. */
    @Test
    void addingAnAccountShowsTheNetworksOrTheOneAsked() throws Exception {
        open("addAccount");
        assertEquals(app.unichat.support.I18n.t("accounts.add"), heading());
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        open("", new app.unichat.api.WindowState.Sheet(app.unichat.api.WindowState.Sheet.Kind.SETTINGS,
                app.unichat.model.Network.TELEGRAM, "addAccount"));
        assertEquals(app.unichat.support.I18n.t("login.connectTitle", "Telegram"), heading());
    }

    /**
     * The window says it can sign in to a site inside itself before any sign-in starts: one started from the menu offers
     * it (the run reads it as it starts).
     */
    @Test
    void aSignInStartedHereOffersTheWindowsOwnSite() throws Exception {
        app.unichat.api.Core.use(new app.unichat.login.FakeBrowserSignIn()); // no real browser is read
        open("accounts");
        FxWait.onFx(() -> SettingsWindow.signIn(roles, app.unichat.model.Network.DISCORD));
        FxWait.until("Discord's ways in", () -> roles.signIns().view().screen() == app.unichat.api.SignIns.Screen.DISCORD);
        assertTrue(roles.signIns().view().choices().stream().anyMatch(c -> c.id().equals("here")), roles.signIns().view().toString());
    }

    /** Cuentas is the core's page; the core's sign-in, drawn here, goes back to it, done or left. */
    @Test
    void theAccountsAreTheCoresAndTheSignInGoesBackToThem() throws Exception {
        open("accounts");
        assertNull(SettingsWindow.signInPage(), "no sign-in drawn");
        assertTrue(FxWait.fx(() -> centre() instanceof ScrollPane sp && sp.getContent() instanceof PageView), "the core's page");
        FxWait.onFx(() -> SettingsWindow.signIn(roles, null));
        assertEquals(app.unichat.support.I18n.t("accounts.add"), heading());
        FxWait.onFx(() -> SettingsWindow.signIn(roles, app.unichat.model.Network.TELEGRAM));
        assertEquals(app.unichat.support.I18n.t("login.connectTitle", "Telegram"), heading(), "another network asked: the core's");
        FxWait.onFx(() -> roles.signIns().back()); // to the networks
        FxWait.settled();
        assertEquals(app.unichat.support.I18n.t("accounts.add"), heading());
        FxWait.onFx(() -> roles.signIns().back()); // to the accounts
        FxWait.settled();
        assertEquals("accounts", SettingsWindow.currentPage());
        assertNull(SettingsWindow.signInPage(), "back on the core's list");
        assertTrue(FxWait.fx(() -> centre() instanceof ScrollPane sp && sp.getContent() instanceof PageView), "drawn again");
    }
}

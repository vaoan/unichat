package app.unichat.ui;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.settings.SettingsWindow;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Add an account" opens Settings on the accounts page by its English id, whatever the UI language. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AccountsShortcutUiTest {
    @Test
    void showAccountsOpensTheAccountsPageInEitherLanguage() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        String before = I18n.locale().getLanguage();
        MockChatService svc = new MockChatService();
        try {
            for (String lang : new String[] {"en", "es"}) {
                I18n.use(lang);
                Stage[] stage = new Stage[1];
                MainView view = FxWait.fx(() -> {
                    stage[0] = new Stage();
                    stage[0].setOpacity(0);
                    MainView v = new MainView(svc, stage[0], () -> { }, u -> { });
                    stage[0].setScene(new Scene(v, 1000, 700));
                    stage[0].show();
                    return v;
                });
                FxWait.settled();
                FxWait.onFx(() -> {
                    view.showSettings();
                    SettingsWindow.select("about");
                });
                FxWait.onFx(view::showAccounts);
                FxWait.until("the accounts page in " + lang, () -> "accounts".equals(SettingsWindow.currentPage()));
                assertEquals("accounts", FxWait.fx(SettingsWindow::currentPage));
                FxWait.onFx(() -> view.addAccount(null));
                assertNotNull(FxWait.fx(SettingsWindow::signInPage), lang + ": adding one shows the networks");
                FxWait.onFx(() -> {
                    Present.of(SettingsWindow.current()).close();
                    view.dispose();
                    stage[0].close();
                });
            }
        } finally {
            I18n.use(before);
            svc.stop();
        }
    }

    /**
     * The window says it signs in to a site inside itself as it is made: a sign-in the core starts before Ajustes ever
     * opened (an alert's fix) offers that site too.
     */
    @Test
    void aSignInStartedBeforeSettingsOpenedOffersTheWindowsOwnSite() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        app.unichat.api.Core.use(new app.unichat.login.FakeBrowserSignIn()); // no real browser is read
        MockChatService svc = new MockChatService();
        app.unichat.api.WindowRoles roles = app.unichat.service.WindowSide.roles(svc, "own-site");
        try {
            MainView view = FxWait.fx(() -> new MainView(svc, new Stage(), roles, () -> { }, u -> { }));
            roles.signIns().start(app.unichat.model.Network.DISCORD);
            FxWait.until("Discord's first screen", () -> roles.signIns().view().screen() != app.unichat.api.SignIns.Screen.WORKING
                    && roles.signIns().view().screen() != app.unichat.api.SignIns.Screen.NONE);
            assertEquals(app.unichat.api.SignIns.Screen.DISCORD, roles.signIns().view().screen(), "its ways in, not the bot's chat");
            assertTrue(roles.signIns().view().choices().stream().anyMatch(c -> c.id().equals("here")), roles.signIns().view().toString());
            FxWait.onFx(view::dispose);
        } finally {
            app.unichat.service.WindowViews.forget(svc);
            svc.stop();
        }
    }
}

package app.unichat.ui;

import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInTexts;
import app.unichat.service.WindowSide;
import app.unichat.support.I18n;
import app.unichat.ui.settings.SettingsWindow;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram let in from another computer and waiting for its two-step password is a line at the Java window's list foot,
 * as X's PIN is (the person, 1.5.3): the core's words, its button reached by Tab with its spoken name, and pressing it
 * opens Telegram's sign-in, which the core resumes at that step.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WaitingSignInFootUiTest {
    private final AccountsDemo svc = new AccountsDemo();
    private final WindowRoles roles = WindowSide.roles(svc, "test-" + UUID.randomUUID());
    @SuppressWarnings("NullAway.Init") // set by the test before anything closes it
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // set by the test before anything closes it
    private MainView view;

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage settings = SettingsWindow.current();
            if (settings != null) settings.close();
            view.dispose();
            stage.close();
            stage.getScene().setRoot(new javafx.scene.layout.Pane());
        });
        svc.stop();
    }

    @Test
    void telegramWaitingForItsPasswordIsAtTheFootAndItsButtonOpensItsSignIn() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.NEEDS_PASSWORD,
                SignInTexts.needsTelegramPassword(), null, "Escritorio"));
        TimelineWindow.toolkit();
        FxWait.onFx(() -> {
            stage = new Stage();
            stage.setOpacity(0);
            view = new MainView(svc, stage, roles, () -> { }, url -> { });
            stage.setScene(new Scene(view, 1000, TimelineWindow.HEIGHT));
            stage.show();
        });
        String line = I18n.t("alerts.needsPassword", "Telegram");
        FxWait.until("the foot's line", () -> view.lookupAll(".account-alert .label").stream()
                .anyMatch(n -> line.equals(((Label) n).getText())));
        String spoken = I18n.t("alerts.typePasswordA11y", "Telegram");
        Button fix = FxWait.fx(() -> view.lookupAll(".account-alert .button").stream().map(Button.class::cast)
                .filter(b -> spoken.equals(b.getAccessibleText())).findFirst().orElseThrow());
        assertTrue(FxWait.fx(fix::isFocusTraversable), "reached by Tab");
        FxWait.onFx(fix::fire);
        Sheet signIn = new Sheet(Sheet.Kind.SETTINGS, Network.TELEGRAM, app.unichat.api.SignIns.PAGE);
        FxWait.until("Telegram's sign-in", () -> signIn.equals(roles.place().place().sheet()));
    }
}

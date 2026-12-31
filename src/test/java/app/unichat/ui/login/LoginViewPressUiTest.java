package app.unichat.ui.login;

import app.unichat.Present;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The first screen's buttons and link, pressed as a person does: each asks the core's {@code Welcome}, or opens its help. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LoginViewPressUiTest {
    private @Nullable Stage stage;
    private @Nullable Person person;

    private LoginView open(LoginViewUiTest.Fake welcome, Consumer<String> openLink) throws InterruptedException {
        PersonWindow.toolkit();
        LoginView v = FxWait.fx(() -> {
            LoginView view = new LoginView(welcome, openLink);
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(view, 700, 800));
            s.setX(0);
            s.setY(100);
            s.show();
            stage = s;
            return view;
        });
        FxWait.settled();
        person = new Person();
        return v;
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (person != null) person.close();
        } finally {
            FxWait.onFx(() -> { if (stage != null) stage.close(); });
        }
    }

    private static Node labeled(LoginView v, String text) throws InterruptedException {
        return FxWait.fx(() -> v.lookupAll("*").stream().filter(n -> n instanceof Labeled l && n.isVisible() && text.equals(l.getText()))
                .findFirst().orElseThrow());
    }

    private Person p() { return Present.of(person); }

    @Test
    @Covers("login/LoginView.java:LoginView.login.signIn")
    void signingInSendsWhatWasTypedToTheCore() throws Exception {
        LoginViewUiTest.Fake fake = new LoginViewUiTest.Fake(false, null);
        LoginView v = open(fake, u -> { });
        List<Node> fields = FxWait.fx(() -> List.copyOf(v.lookupAll(".login-field")));
        String[] typed = {"matrix", "ana", "secreto"};
        for (int i = 0; i < typed.length; i++) {
            p().press(fields.get(i));
            p().type(typed[i]);
        }
        Node signIn = labeled(v, I18n.t("login.signIn"));
        Person.reachable(signIn);
        p().press(signIn);
        FxWait.until("asked the core", () -> !fake.asked.isEmpty());
        assertEquals(List.of("matrix ana secreto"), fake.asked);
    }

    @Test
    @Covers("login/LoginView.java:LoginView.login.useLocal")
    void thisComputersServerIsAskedOfTheCore() throws Exception {
        LoginViewUiTest.Fake fake = new LoginViewUiTest.Fake(true, null);
        LoginView v = open(fake, u -> { });
        Node local = labeled(v, I18n.t("login.useLocal"));
        Person.reachable(local);
        p().press(local);
        FxWait.until("asked the core", () -> fake.asked.equals(List.of("local")));
    }

    @Test
    @Covers("login/LoginView.java:demoButton.login.tryDemo")
    void theDemoIsAskedOfTheCore() throws Exception {
        LoginViewUiTest.Fake fake = new LoginViewUiTest.Fake(false, null);
        LoginView v = open(fake, u -> { });
        Node demo = labeled(v, I18n.t("login.tryDemo"));
        Person.reachable(demo);
        p().press(demo);
        FxWait.until("asked the core", () -> fake.asked.equals(List.of("demo")));
    }

    @Test
    @Covers("login/LoginView.java:helpLink.login.noServerHelp")
    void theHelpLinkOpensTheCoresAddress() throws Exception {
        List<String> opened = new CopyOnWriteArrayList<>();
        LoginView v = open(new LoginViewUiTest.Fake(false, null), opened::add);
        Node help = labeled(v, I18n.t("login.noServerHelp"));
        Person.reachable(help);
        p().press(help);
        assertEquals(List.of("https://help.example/bridges"), opened);
    }
}

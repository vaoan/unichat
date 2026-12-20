package app.unichat.ui.login;

import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.service.SignIn;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first screen signs in only through {@link SignIn}: its own server, this computer's, or neither. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LoginViewUiTest {
    /** A sign-in that answers with what the test gives it, and records what it was asked. */
    private static final class Fake implements SignIn {
        final boolean local;
        final @Nullable String fails;
        final ChatService session = new MockChatService();
        final List<String> asked = new CopyOnWriteArrayList<>();

        Fake(boolean local, @Nullable String fails) {
            this.local = local;
            this.fails = fails;
        }

        @Override public boolean localAvailable() { return local; }
        @Override public CompletableFuture<ChatService> login(String server, String user, String password) {
            asked.add(server + " " + user + " " + password);
            return fails == null ? CompletableFuture.completedFuture(session) : CompletableFuture.failedFuture(new IOException(fails));
        }
        @Override public ChatService useLocal(Consumer<String> progress) throws IOException {
            asked.add("local");
            progress.accept("installing");
            if (fails != null) throw new IOException(fails);
            return session;
        }
    }

    private final List<ChatService> signedIn = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    private LoginView open(SignIn signIn) throws InterruptedException {
        return FxWait.fx(() -> {
            LoginView v = new LoginView(signIn, signedIn::add, () -> { }, u -> { });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(v, 700, 800));
            s.show();
            return v;
        });
    }

    private static Optional<Button> button(LoginView v, String text) throws InterruptedException {
        return FxWait.fx(() -> v.lookupAll(".button").stream().map(Button.class::cast).filter(b -> b.isVisible() && text.equals(b.getText())).findFirst());
    }

    @Test
    void thisComputersServerSignsInThroughTheRole() throws InterruptedException {
        Fake fake = new Fake(true, null);
        LoginView v = open(fake);
        FxWait.onFx(() -> button(v, I18n.t("login.useLocal")).orElseThrow().fire());
        FxWait.until("signed in", () -> signedIn.size() == 1);
        assertSame(fake.session, signedIn.getFirst());
        assertEquals(List.of("local"), fake.asked);
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }

    @Test
    void withoutALocalServerItsButtonIsntOffered() throws InterruptedException {
        LoginView v = open(new Fake(false, null));
        assertTrue(button(v, I18n.t("login.useLocal")).isEmpty());
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }

    @Test
    void anOwnServerThatRefusesSaysWhyAndSignsNothingIn() throws InterruptedException {
        Fake fake = new Fake(false, "wrong password");
        LoginView v = open(fake);
        FxWait.onFx(() -> {
            List<TextField> fields = v.lookupAll(".login-field").stream().map(TextField.class::cast).toList();
            fields.get(0).setText("https://matrix.example");
            fields.get(1).setText("ana");
            ((PasswordField) fields.get(2)).setText("secret");
            button(v, I18n.t("login.signIn")).orElseThrow().fire();
        });
        Label error = FxWait.fx(() -> (Label) v.lookup(".login-error"));
        FxWait.until("the error shown", error::isVisible);
        assertTrue(FxWait.fx(error::getText).contains("wrong password"), FxWait.fx(error::getText));
        assertEquals(List.of("https://matrix.example ana secret"), fake.asked);
        assertFalse(signedIn.stream().findAny().isPresent());
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }
}

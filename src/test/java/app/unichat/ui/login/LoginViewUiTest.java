package app.unichat.ui.login;

import app.unichat.api.Welcome;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first screen signs in only through the core's {@link Welcome}: its own server, this computer's, the demo. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LoginViewUiTest {
    /** A welcome that answers with what the test gives it, and records what it was asked. */
    private static final class Fake implements Welcome {
        final boolean local;
        final @Nullable String fails;
        final List<String> asked = new CopyOnWriteArrayList<>();

        Fake(boolean local, @Nullable String fails) {
            this.local = local;
            this.fails = fails;
        }

        private CompletableFuture<Started> answer(String what) {
            asked.add(what);
            return fails == null ? CompletableFuture.completedFuture(new Started(true)) : CompletableFuture.failedFuture(new IOException(fails));
        }

        @Override public boolean signedIn() { return false; }
        @Override public boolean localAvailable() { return local; }
        @Override public CompletableFuture<Started> login(String server, String user, String password) {
            return answer(server + " " + user + " " + password);
        }
        @Override public CompletableFuture<Started> useLocal(Consumer<String> progress) {
            progress.accept("installing");
            return answer("local");
        }
        @Override public CompletableFuture<Started> demo() { return answer("demo"); }
        @Override public void onSignedIn(@Nullable Runnable l) { /* the window that shows the chats hears it */ }
        @Override public void onSignedOut(@Nullable Runnable l) { /* nor this */ }
        @Override public void quit() { asked.add("quit"); }
        @Override public String helpAddress() { return "https://help.example/bridges"; }
    }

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

    private LoginView open(Welcome welcome) throws InterruptedException {
        return open(welcome, u -> { });
    }

    private LoginView open(Welcome welcome, Consumer<String> openLink) throws InterruptedException {
        return FxWait.fx(() -> {
            LoginView v = new LoginView(welcome, openLink);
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
        FxWait.until("asked the core", () -> fake.asked.equals(List.of("local")));
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }

    @Test
    void theDemoIsTheCoresToo() throws InterruptedException {
        Fake fake = new Fake(false, null);
        LoginView v = open(fake);
        FxWait.onFx(() -> button(v, I18n.t("login.tryDemo")).orElseThrow().fire());
        FxWait.until("asked the core", () -> fake.asked.equals(List.of("demo")));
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
            fields.get(2).setText("secret");
            button(v, I18n.t("login.signIn")).orElseThrow().fire();
        });
        Label error = FxWait.fx(() -> (Label) v.lookup(".login-error"));
        FxWait.until("the error shown", error::isVisible);
        assertTrue(FxWait.fx(error::getText).contains("wrong password"), FxWait.fx(error::getText));
        assertEquals(List.of("https://matrix.example ana secret"), fake.asked);
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }

    /** The help link goes where the core says, the same page the web window links to. */
    @Test
    void theHelpLinkOpensTheCoresAddress() throws InterruptedException {
        List<String> opened = new CopyOnWriteArrayList<>();
        LoginView v = open(new Fake(false, null), opened::add);
        FxWait.onFx(() -> ((javafx.scene.control.Hyperlink) v.lookup(".login-help")).fire());
        assertEquals(List.of("https://help.example/bridges"), opened);
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }

    /** A blank field is the core's to refuse: the window asks, and shows the core's words. */
    @Test
    void aBlankFieldIsAskedOfTheCoreAndItsWordsShown() throws InterruptedException {
        Fake fake = new Fake(false, "the core's own words");
        LoginView v = open(fake);
        FxWait.onFx(() -> button(v, I18n.t("login.signIn")).orElseThrow().fire());
        Label error = FxWait.fx(() -> (Label) v.lookup(".login-error"));
        FxWait.until("the error shown", error::isVisible);
        assertEquals("the core's own words", FxWait.fx(error::getText));
        assertEquals(List.of("  "), fake.asked);
        FxWait.onFx(() -> v.getScene().getWindow().hide());
    }
}

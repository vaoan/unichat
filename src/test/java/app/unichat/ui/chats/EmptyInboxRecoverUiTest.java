package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.cloud.VaultFixture;
import app.unichat.model.Account;
import app.unichat.model.Chat;
import app.unichat.service.BridgeDemo;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.desktop.Notifier;
import app.unichat.ui.login.AccountsPane;
import app.unichat.ui.settings.CloudPage;
import app.unichat.ui.settings.RecoverPane;
import app.unichat.ui.settings.SettingsWindow;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A fresh Unichat (no network yet) offers "Recuperar desde la nube" where it offers signing in to one. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EmptyInboxRecoverUiTest {
    @TempDir
    Path dir;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private VaultFixture account;

    /** A bridge service on a fresh computer: no account, no chat. */
    private static final class Fresh extends BridgeDemo {
        @Override public List<Account> accounts() { return List.of(); }
        @Override public List<Chat> chats() { return List.of(); }
    }

    /** The demo with nothing in it: no bridge to sign in through, so nothing to recover into. */
    private static final class EmptyDemo extends MockChatService {
        @Override public List<Account> accounts() { return List.of(); }
        @Override public List<Chat> chats() { return List.of(); }
    }

    /** The demo's bridge with its accounts and no chat: the list is empty, but a network is there. */
    private static final class NoChats extends BridgeDemo {
        @Override public List<Chat> chats() { return List.of(); }
    }

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void cloud() throws Exception {
        account = new VaultFixture(dir);
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage s = SettingsWindow.current();
            if (s != null) s.close();
        });
        CloudPage.use(null);
        account.close();
    }

    private record Window(Stage stage, MainView view) {}

    private Window window(ChatService svc) throws InterruptedException {
        Window w = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            MainView v = new MainView(svc, s, new Notifier(() -> { }, () -> { }, id -> { }, () -> { }), () -> { }, u -> { });
            v.useCloud(account.cloud());
            s.setScene(new Scene(v, 1000, 700));
            s.show();
            return new Window(s, v);
        });
        FxWait.settled();
        return w;
    }

    private static void closeWindow(Window w) throws InterruptedException {
        FxWait.onFx(() -> {
            w.view().dispose();
            w.stage().close();
        });
    }

    private static @Nullable Button recoverIn(Parent root) {
        return root.lookupAll(".button").stream().filter(n -> n instanceof Button b && b.isVisible()
                && I18n.t("recover.button").equals(b.getText())).map(n -> (Button) n).findFirst().orElse(null);
    }

    private static void enter(Node at) throws InterruptedException {
        FxWait.onFx(() -> Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false)));
    }

    private static boolean recoverShowing() {
        Stage s = SettingsWindow.current();
        return s != null && s.getScene().getRoot().lookup(".recover-pane") instanceof RecoverPane;
    }

    @Test
    void theEmptyInboxOffersRecoveringFromTheCloud() throws Exception {
        Fresh fresh = new Fresh();
        Window w = window(fresh);
        try {
            assertTrue(FxWait.fx(() -> w.view().lookup(".chat-list").lookupAll(".label").stream()
                    .anyMatch(n -> I18n.t("chatList.empty.noNetwork").equals(((javafx.scene.control.Label) n).getText()))));
            Button recover = Present.of(FxWait.fx(() -> recoverIn(w.view())));
            assertEquals(I18n.t("recover.button"), FxWait.fx(recover::getAccessibleText));
            enter(recover);
            FxWait.until("Ajustes → Cuentas on the recovery", EmptyInboxRecoverUiTest::recoverShowing);
            assertEquals("accounts", SettingsWindow.currentPage());
        } finally {
            closeWindow(w);
            fresh.stop();
        }
        for (ChatService other : List.<ChatService>of(new NoChats(), new EmptyDemo())) {
            Window o = window(other);
            try {
                assertNull(FxWait.fx(() -> recoverIn(o.view())), other.getClass().getSimpleName() + ": not offered");
            } finally {
                closeWindow(o);
                other.stop();
            }
        }
    }

    @Test
    void theEmptyAccountsListOffersItToo() throws Exception {
        Fresh fresh = new Fresh();
        Stage[] stage = new Stage[1];
        CloudPage.use(account.cloud());
        AccountsPane pane = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            AccountsPane p = new AccountsPane(fresh, t -> { }, id -> { });
            stage[0].setScene(new Scene(p, 700, 600));
            stage[0].show();
            return p;
        });
        try {
            FxWait.settled();
            Button recover = Present.of(FxWait.fx(() -> recoverIn(pane)));
            Button add = FxWait.fx(() -> pane.lookupAll(".button").stream().filter(n -> n instanceof Button b
                    && I18n.t("accounts.add").equals(b.getText())).map(n -> (Button) n).findFirst().orElseThrow());
            assertTrue(FxWait.fx(() -> recover.getParent() == add.getParent()), "beside Agregar cuenta");
            enter(recover);
            FxWait.until("the recovery", () -> pane.lookup(".recover-pane") != null);
            assertEquals(I18n.t("recover.title"), FxWait.fx(() -> ((javafx.scene.control.Label) pane.lookup(".sheet-title")).getText()));
            FxWait.onFx(pane::showList); // back
            CloudPage.use(null);
            FxWait.onFx(pane::showList);
            assertNull(FxWait.fx(() -> recoverIn(pane)), "no cloud in this session: nothing to recover from");
            assertNotNull(FxWait.fx(() -> pane.lookup(".button")));
            assertFalse(FxWait.fx(() -> pane.lookup(".recover-pane") != null));
        } finally {
            FxWait.onFx(() -> {
                pane.dispose();
                stage[0].close();
            });
            fresh.stop();
        }
    }
}

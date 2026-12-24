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

    /** A bridge service on a fresh computer: no account, no chat, no server to add. */
    private static final class Fresh extends BridgeDemo {
        @Override public List<Account> accounts() { return List.of(); }
        @Override public List<Chat> chats() { return List.of(); }
        @Override public java.util.concurrent.CompletableFuture<List<GroupOffer>> groupOffers(app.unichat.model.Network network) {
            return java.util.concurrent.CompletableFuture.completedFuture(List.of());
        }
    }

    /** The demo with nothing in it: no bridge to sign in through, so nothing to recover into. */
    private static final class EmptyDemo extends MockChatService {
        @Override public List<Account> accounts() { return List.of(); }
        @Override public List<Chat> chats() { return List.of(); }
    }

    /**
     * A bridge service whose one account is waiting to sign in again: no network connected, but not a fresh computer. No
     * server to add either: the list would draw those, and the empty text wouldn't show.
     */
    private static final class SignedOut extends BridgeDemo {
        @Override public List<Account> accounts() {
            return List.of(new Account("whatsapp:1", app.unichat.model.Network.WHATSAPP, "Personal", app.unichat.model.AccountStatus.NEEDS_LOGIN, null));
        }
        @Override public List<Chat> chats() { return List.of(); }
        @Override public java.util.concurrent.CompletableFuture<List<GroupOffer>> groupOffers(app.unichat.model.Network network) {
            return java.util.concurrent.CompletableFuture.completedFuture(List.of());
        }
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
        app.unichat.settings.Settings.get().setFontScale(1.0);
    }

    /** Tab from {@code from} until {@code target} has the focus; false when it never does. */
    private static boolean tabReaches(Node from, Node target) throws InterruptedException {
        FxWait.onFx(from::requestFocus);
        for (int i = 0; i < 60; i++) {
            if (FxWait.fx(() -> target.getScene().getFocusOwner() == target)) return true;
            FxWait.onFx(() -> {
                Node at = target.getScene().getFocusOwner();
                Event.fireEvent(at == null ? from : at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
            });
            FxWait.settled();
        }
        return false;
    }

    @Test
    void theInboxOfferIsReachedByTabAndFitsAt160Percent() throws Exception {
        app.unichat.settings.Settings.get().setFontScale(1.6);
        Fresh fresh = new Fresh();
        Window w = window(fresh);
        try {
            Button recover = Present.of(FxWait.fx(() -> recoverIn(w.view())));
            Node search = Present.of(FxWait.fx(() -> {
                Node pane = recover;
                while (pane != null && !(pane instanceof ChatListPane)) pane = pane.getParent();
                return pane == null ? null : pane.lookup(".search-field");
            }));
            assertTrue(tabReaches(search, recover), "Tab from the search box reaches it");
            assertFalse(FxWait.fx(recover::isTextTruncated), "its text whole at 160 %");
            // Linux's fonts are wider than the Mac's: the button lost its end there, in CI only. A wide font shows it here.
            FxWait.onFx(() -> recover.setStyle("-fx-font-family: 'Monospaced';"));
            FxWait.settled();
            assertFalse(FxWait.fx(recover::isTextTruncated), "its text whole at 160 % in a wide font");
            assertTrue(FxWait.fx(() -> recover.getHeight() >= recover.prefHeight(recover.getWidth()) - 1), "never cut in height either");
            assertTrue(FxWait.fx(() -> recover.getFont().getSize() > 15), "it grew with the setting");
            javafx.scene.control.Label empty = FxWait.fx(() -> (javafx.scene.control.Label) w.view().lookup(".empty-label"));
            assertFalse(FxWait.fx(empty::isTextTruncated), "what it says above it, whole");
            // Where the two don't fit the list's height (a low window, Linux's taller fonts) the text gave way, losing its
            // last lines: both stay whole, and Tab brings the button into sight.
            FxWait.onFx(() -> {
                empty.setStyle("-fx-font-family: 'Monospaced';");
                w.stage().setHeight(480);
            });
            FxWait.settled();
            assertFalse(FxWait.fx(empty::isTextTruncated), "whole where there's little height");
            assertTrue(FxWait.fx(() -> recover.getHeight() >= recover.prefHeight(recover.getWidth()) - 1), "the button too");
            assertTrue(tabReaches(search, recover), "Tab still reaches it");
            FxWait.settled();
            double below = FxWait.fx(() -> {
                Node list = Present.of(w.view().lookup(".chat-list"));
                Node text = Present.of(recover.lookup(".text"));
                return text.localToScene(text.getBoundsInLocal()).getMaxY() - list.localToScene(list.getBoundsInLocal()).getMaxY();
            });
            assertTrue(below < 1, "the focused button's text is in sight, not " + below + " px below the list's end");
        } finally {
            closeWindow(w);
            fresh.stop();
        }
    }

    @Test
    void theInboxOffersItOnlyWithNoAccountAtAllAsTheAccountsListDoes() throws Exception {
        SignedOut out = new SignedOut();
        Window w = window(out);
        try {
            assertTrue(FxWait.fx(() -> w.view().lookup(".chat-list").lookupAll(".label").stream()
                    .anyMatch(n -> I18n.t("chatList.empty.noNetwork").equals(((javafx.scene.control.Label) n).getText()))), "no network connected");
            assertNull(FxWait.fx(() -> recoverIn(w.view())), "an account here waiting to sign in again: not a fresh computer");
        } finally {
            closeWindow(w);
            out.stop();
        }
    }

    @Test
    void theAccountsListOfferIsReachedByTabAndFitsAt160Percent() throws Exception {
        app.unichat.settings.Settings.get().setFontScale(1.6);
        Fresh fresh = new Fresh();
        Stage[] stage = new Stage[1];
        CloudPage.use(account.cloud());
        AccountsPane pane = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            AccountsPane p = new AccountsPane(fresh, t -> { }, id -> { });
            Scene scene = new Scene(p, 700, 600);
            app.unichat.ui.Theme.register(scene);
            stage[0].setScene(scene);
            stage[0].show();
            return p;
        });
        try {
            FxWait.settled();
            Button recover = Present.of(FxWait.fx(() -> recoverIn(pane)));
            Button add = Present.of(FxWait.fx(() -> addIn(pane)));
            assertTrue(tabReaches(add, recover), "Tab from Agregar cuenta reaches it");
            assertFalse(FxWait.fx(recover::isTextTruncated), "its text whole at 160 %");
            // Linux's fonts are wider than the Mac's: the button lost its end there, in CI only. A wide font shows it here.
            FxWait.onFx(() -> recover.setStyle("-fx-font-family: 'Monospaced';"));
            FxWait.settled();
            assertFalse(FxWait.fx(recover::isTextTruncated), "its text whole at 160 % in a wide font");
            assertTrue(FxWait.fx(() -> recover.getHeight() >= recover.prefHeight(recover.getWidth()) - 1), "never cut in height either");
            assertTrue(FxWait.fx(() -> recover.getFont().getSize() > 15), "it grew with the setting");
            List<String> squeezed = FxWait.fx(() -> app.unichat.ui.settings.Squeezed.under(pane, "accounts @160 %"));
            assertTrue(squeezed.isEmpty(), "cut or squeezed:\n" + String.join("\n", squeezed));
        } finally {
            FxWait.onFx(() -> {
                pane.dispose();
                stage[0].close();
            });
            fresh.stop();
        }
    }

    private static @Nullable Button addIn(Parent root) {
        return root.lookupAll(".button").stream().filter(n -> n instanceof Button b && b.isVisible()
                && I18n.t("accounts.add").equals(b.getText())).map(n -> (Button) n).findFirst().orElse(null);
    }

    private record Window(Stage stage, MainView view) {}

    private Window window(ChatService svc) throws InterruptedException {
        app.unichat.service.WindowViews.of(svc).useCloud(account.cloud()); // the core's, as the session gives it (SessionCore)
        Window w = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            MainView v = new MainView(svc, s, () -> { }, u -> { });
            v.useCloud(account.cloud());
            Scene scene = new Scene(v, 1000, 700);
            app.unichat.ui.Theme.register(scene); // the text's size, as the app's window has it
            s.setScene(scene);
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

    /** "Recuperar desde la nube" as the person sees it: on screen (it and everything it's in shown, laid out), or null. */
    private static @Nullable Button recoverIn(Parent root) {
        return root.lookupAll(".button").stream().filter(n -> n instanceof Button b && onScreen(b)
                && I18n.t("recover.button").equals(b.getText())).map(n -> (Button) n).findFirst().orElse(null);
    }

    private static boolean onScreen(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        javafx.geometry.Bounds b = n.localToScene(n.getLayoutBounds());
        return n.getScene() != null && b.getWidth() > 0 && b.getHeight() > 0 && b.getMinX() >= 0 && b.getMaxY() <= n.getScene().getHeight();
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
            Button add = Present.of(FxWait.fx(() -> addIn(pane)));
            assertTrue(FxWait.fx(() -> recover.getParent() == add.getParent()), "beside Agregar cuenta");
            enter(recover);
            FxWait.until("the recovery", () -> pane.lookup(".recover-pane") != null);
            assertEquals(I18n.t("recover.title"), FxWait.fx(() -> ((javafx.scene.control.Label) pane.lookup(".sheet-title")).getText()));
            FxWait.onFx(pane::showList); // back
            CloudPage.use(null);
            FxWait.onFx(pane::showList);
            assertNull(FxWait.fx(() -> recoverIn(pane)), "no cloud in this session: nothing to recover from");
            assertNotNull(FxWait.fx(() -> addIn(pane)), "Agregar cuenta still offered");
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

package app.unichat.ui.login;

import app.unichat.Present;
import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.settings.Settings;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import app.unichat.ui.settings.Squeezed;
import app.unichat.ui.settings.SettingsWindow;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Cuentas shows each account signed in by itself from the vault, and each that failed with a way back. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SharedSignInLinesUiTest {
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
        Platform.setImplicitExit(false);
    }

    private static List<String> texts(Node root) {
        List<String> out = new ArrayList<>();
        for (Node n : root.lookupAll(".label")) if (n instanceof Label l && l.getText() != null) out.add(l.getText());
        return out;
    }

    @Test
    void eachSignInAndEachFailureIsShownWithAWayBack() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        svc.outcomes = List.of(new SignInOutcome(Network.INSTAGRAM, "4242", State.SIGNED_IN, null),
                new SignInOutcome(Network.X, "99", State.FAILED, "Enter your X Chat PIN"),
                new SignInOutcome(Network.X, "77", State.NEEDS_PIN, "Wrong PIN, 9 tries left", "Ana"));
        String scale = Settings.get().getString("ui.fontScale");
        List<String> bad = new ArrayList<>();
        try {
            for (double fontScale : new double[] {1.0, 1.6}) {
                Settings.get().setFontScale(fontScale);
                Stage owner = FxWait.fx(() -> {
                    Stage o = new Stage();
                    o.setOpacity(0);
                    o.show();
                    SettingsWindow.show(o, svc, app.unichat.ui.settings.WindowOfItsOwn.of(svc), () -> { }, () -> { }, id -> { }, t -> { });
                    SettingsWindow.select("accounts");
                    Theme.applyAll();
                    return o;
                });
                FxWait.settled();
                Parent root = FxWait.fx(() -> Present.of(SettingsWindow.current()).getScene().getRoot());
                List<Node> lines = FxWait.fx(() -> List.copyOf(root.lookupAll(".shared-sign-in-line")));
                assertEquals(3, lines.size());
                List<String> first = FxWait.fx(() -> texts(lines.get(0)));
                List<String> second = FxWait.fx(() -> texts(lines.get(1)));
                assertTrue(first.containsAll(List.of("Instagram", "4242", "Sesión iniciada desde la bóveda")), first.toString());
                assertTrue(second.containsAll(List.of("X", "99", "No se pudo iniciar sesión desde la bóveda", "Enter your X Chat PIN")),
                        second.toString());
                assertEquals(List.of(), FxWait.fx(() -> List.copyOf(lines.get(0).lookupAll(".button"))), "a sign-in that worked needs nothing");
                Button again = FxWait.fx(() -> (Button) lines.get(1).lookup(".button"));
                assertEquals("Iniciar sesión de nuevo", FxWait.fx(again::getText));
                assertEquals("Iniciar sesión de nuevo en X", FxWait.fx(again::getAccessibleText));
                for (Node line : lines) bad.addAll(FxWait.fx(() -> Squeezed.under(line, "accounts @" + fontScale)));
                assertFalse(FxWait.fx(again::isTextTruncated), "the button is cut at " + fontScale);
                List<String> third = FxWait.fx(() -> texts(lines.get(2)));
                assertTrue(third.containsAll(List.of("X", "Ana", "Falta tu PIN de X Chat para terminar", "Wrong PIN, 9 tries left")),
                        third.toString());
                for (Node b : FxWait.fx(() -> List.copyOf(lines.get(2).lookupAll(".button")))) {
                    assertFalse(FxWait.fx(((Button) b)::isTextTruncated), ((Button) b).getText() + " is cut at " + fontScale);
                }
                javafx.scene.control.PasswordField pin = FxWait.fx(() -> (javafx.scene.control.PasswordField) lines.get(2).lookup(".password-field"));
                assertTrue(FxWait.fx(() -> pin.getWidth() >= pin.prefWidth(-1) - 1), "the PIN box is squeezed at " + fontScale);
                FxWait.onFx(() -> {
                    Present.of(SettingsWindow.current()).close();
                    owner.close();
                });
            }
            assertTrue(bad.isEmpty(), "cut or squeezed:\n" + String.join("\n", bad));
        } finally {
            Settings.get().set("ui.fontScale", scale);
            svc.stop();
        }
    }

    @Test
    void theWayBackIsReachedByTabAndEnterStartsThatNetworksLogin() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.FAILED, null));
        Stage[] stage = new Stage[1];
        AccountsPane pane = pane(svc, stage, new ArrayList<>());
        try {
            FxWait.settled();
            Button again = FxWait.fx(() -> (Button) pane.lookup(".shared-sign-in-line .button"));
            List<Node> passed = new ArrayList<>();
            FxWait.onFx(() -> pane.lookupAll(".button").stream().filter(n -> n != again).findFirst().orElseThrow().requestFocus());
            for (int i = 0; i < 12 && FxWait.fx(() -> pane.getScene().getFocusOwner()) != again; i++) {
                FxWait.onFx(() -> {
                    Node at = pane.getScene().getFocusOwner();
                    passed.add(at);
                    Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
                });
                FxWait.settled();
            }
            assertSame(again, FxWait.fx(() -> pane.getScene().getFocusOwner()), "Tab reaches it, past " + passed);
            FxWait.onFx(() -> Event.fireEvent(again, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false)));
            FxWait.until("X's login starts", () -> texts(pane).contains("Conectar X"));
        } finally {
            FxWait.onFx(() -> {
                pane.dispose();
                stage[0].close();
            });
            svc.stop();
        }
    }

    /** An AccountsPane on a hidden stage showing {@code svc}'s lines; closed by the caller. */
    private static AccountsPane pane(BridgeDemo svc, Stage[] stage, List<String> toasts) throws InterruptedException {
        return FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            AccountsPane p = new AccountsPane(svc, toasts::add, id -> { });
            javafx.scene.Scene sc = new javafx.scene.Scene(p, 700, 600);
            Theme.register(sc);
            stage[0].setScene(sc);
            stage[0].show();
            return p;
        });
    }

    private static void type(Node at, String keys) throws InterruptedException {
        for (int i = 0; i < keys.length(); i++) {
            String c = keys.substring(i, i + 1);
            FxWait.onFx(() -> Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_TYPED, c, "", KeyCode.UNDEFINED,
                    false, false, false, false)));
        }
    }

    @Test
    void xsPinIsTypedWithTheKeyboardAndNeverKept() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.NEEDS_PIN, null));
        Stage[] stage = new Stage[1];
        List<String> toasts = new java.util.concurrent.CopyOnWriteArrayList<>();
        AccountsPane pane = pane(svc, stage, toasts);
        try {
            FxWait.settled();
            javafx.scene.control.PasswordField pin = FxWait.fx(() -> (javafx.scene.control.PasswordField) pane.lookup(".shared-sign-in-line .password-field"));
            assertEquals("PIN de X Chat para terminar de iniciar sesión en X", FxWait.fx(pin::getAccessibleText));
            List<Node> passed = new ArrayList<>();
            FxWait.onFx(() -> pane.lookupAll(".button").stream().findFirst().orElseThrow().requestFocus());
            for (int i = 0; i < 12 && FxWait.fx(() -> pane.getScene().getFocusOwner()) != pin; i++) {
                FxWait.onFx(() -> {
                    Node at = pane.getScene().getFocusOwner();
                    passed.add(at);
                    Event.fireEvent(at, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false));
                });
                FxWait.settled();
            }
            assertSame(pin, FxWait.fx(() -> pane.getScene().getFocusOwner()), "Tab reaches the PIN, past " + passed);
            type(pin, "12a345");
            assertEquals("1234", FxWait.fx(pin::getText), "four digits, nothing else");
            FxWait.onFx(() -> Event.fireEvent(pin, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false)));
            FxWait.until("the PIN is sent", () -> svc.pins.size() == 1);
            assertEquals(List.of("X 99 1234"), svc.pins);
            assertEquals("", FxWait.fx(pin::getText), "not kept in the box");
            FxWait.until("how it went is said", () -> !toasts.isEmpty());
            assertEquals(List.of("X · 99: Sesión iniciada desde la bóveda"), toasts);
        } finally {
            FxWait.onFx(() -> {
                pane.dispose();
                stage[0].close();
            });
            svc.stop();
        }
    }

    @Test
    void theButtonSendsOnlyFourDigitsAndCancelGivesUp() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.NEEDS_PIN, null));
        Stage[] stage = new Stage[1];
        AccountsPane pane = pane(svc, stage, new java.util.concurrent.CopyOnWriteArrayList<>());
        try {
            FxWait.settled();
            Node line = FxWait.fx(() -> pane.lookup(".shared-sign-in-line"));
            javafx.scene.control.PasswordField pin = FxWait.fx(() -> (javafx.scene.control.PasswordField) line.lookup(".password-field"));
            List<Button> buttons = FxWait.fx(() -> line.lookupAll(".button").stream().map(b -> (Button) b).toList());
            Button send = buttons.stream().filter(b -> "Terminar".equals(b.getText())).findFirst().orElseThrow();
            Button cancel = buttons.stream().filter(b -> "Cancelar".equals(b.getText())).findFirst().orElseThrow();
            type(pin, "12");
            assertTrue(FxWait.fx(send::isDisabled), "not with two digits");
            type(pin, "34");
            assertFalse(FxWait.fx(send::isDisabled));
            FxWait.onFx(send::fire);
            FxWait.until("the PIN is sent", () -> svc.pins.size() == 1);
            assertEquals(List.of("X 99 1234"), svc.pins);
            FxWait.onFx(cancel::fire);
            FxWait.until("the login is given up", () -> svc.cancelled.size() == 1);
            assertEquals(List.of("X 99"), svc.cancelled);
        } finally {
            FxWait.onFx(() -> {
                pane.dispose();
                stage[0].close();
            });
            svc.stop();
        }
    }
}

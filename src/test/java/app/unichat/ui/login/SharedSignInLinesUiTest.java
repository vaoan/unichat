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
                new SignInOutcome(Network.X, "99", State.FAILED, "Enter your X Chat PIN"));
        String scale = Settings.get().getString("ui.fontScale");
        List<String> bad = new ArrayList<>();
        try {
            for (double fontScale : new double[] {1.0, 1.6}) {
                Settings.get().setFontScale(fontScale);
                Stage owner = FxWait.fx(() -> {
                    Stage o = new Stage();
                    o.setOpacity(0);
                    o.show();
                    SettingsWindow.show(o, svc, () -> { }, () -> { }, id -> { }, t -> { });
                    SettingsWindow.select("accounts");
                    Theme.applyAll();
                    return o;
                });
                FxWait.settled();
                Parent root = FxWait.fx(() -> Present.of(SettingsWindow.current()).getScene().getRoot());
                List<Node> lines = FxWait.fx(() -> List.copyOf(root.lookupAll(".shared-sign-in-line")));
                assertEquals(2, lines.size());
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
        AccountsPane pane = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            AccountsPane p = new AccountsPane(svc, t -> { }, id -> { });
            javafx.scene.Scene sc = new javafx.scene.Scene(p, 700, 600);
            Theme.register(sc);
            stage[0].setScene(sc);
            stage[0].show();
            return p;
        });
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
}

package app.unichat.ui;

import app.unichat.api.Bars;
import app.unichat.model.Network;
import app.unichat.ui.chats.AccountAlertBar;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The alerts at the list's foot draw the core's lines ({@link Bars#alerts}): a phone-link notice has its fix and its
 * cross, both reachable by keyboard with their spoken names, each told to the core; an alert the core gives no dismiss
 * has no cross.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AccountAlertBarUiTest {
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

    @Test
    void aPhoneLinkNoticeHasItsFixAndItsCrossEachToldToTheCore() throws Exception {
        Bars.AccountAlert phone = new Bars.AccountAlert(Network.WHATSAPP, "WhatsApp está en Escritorio pero no aquí",
                "WhatsApp tiene la sesión iniciada en Escritorio", "Vincular aquí", "Vincular WhatsApp aquí", "Descartar el aviso de WhatsApp");
        Bars.AccountAlert closed = new Bars.AccountAlert(Network.SIGNAL, "Signal: sesión cerrada", "Signal: se cerró la sesión",
                "Vincular", "Volver a vincular Signal");
        List<Network> fixed = new CopyOnWriteArrayList<>();
        List<Network> dismissed = new CopyOnWriteArrayList<>();
        Stage[] stage = new Stage[1];
        AccountAlertBar bar = FxWait.fx(() -> {
            AccountAlertBar b = new AccountAlertBar(fixed::add, dismissed::add);
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            stage[0].setScene(new Scene(b, 500, 160));
            stage[0].show();
            return b;
        });
        try {
            FxWait.onFx(() -> bar.show(List.of(phone, closed)));
            assertTrue(FxWait.fx(bar::isVisible));
            assertTrue(FxWait.fx(() -> bar.lookupAll(".label").stream().anyMatch(n -> phone.line().equals(((Label) n).getText()))),
                    "it says the core's line");
            List<Button> buttons = FxWait.fx(() -> bar.lookupAll(".button").stream().map(Button.class::cast).toList());
            assertEquals(List.of(phone.fixA11y(), phone.dismiss(), closed.fixA11y()),
                    FxWait.fx(() -> buttons.stream().map(Node::getAccessibleText).toList()), "a cross only where the core gives one");
            assertTrue(FxWait.fx(() -> buttons.stream().allMatch(Node::isFocusTraversable)), "each reached by Tab");

            FxWait.onFx(() -> buttons.get(0).fire());
            assertEquals(List.of(Network.WHATSAPP), fixed);
            FxWait.onFx(() -> buttons.get(1).fire());
            assertEquals(List.of(Network.WHATSAPP), dismissed, "the cross tells the core");
            FxWait.onFx(() -> buttons.get(2).fire());
            assertEquals(List.of(Network.WHATSAPP, Network.SIGNAL), fixed);
        } finally {
            FxWait.onFx(stage[0]::close);
        }
    }
}

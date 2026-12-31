package app.unichat.ui.chats;

import app.unichat.api.Bars;
import app.unichat.model.Network;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.TaskBar;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The bars that draw the core's lines (the account alerts at the list's foot, the bars of work on top), pressed as a
 * person does: each button tells the core what was pressed, and a bar's chat link opens its chat.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FootBarsPressUiTest {
    private @Nullable Stage stage;
    private @Nullable Person person;

    @BeforeEach
    void toolkit() throws Exception {
        PersonWindow.toolkit();
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (person != null) person.close();
        } finally {
            FxWait.onFx(() -> { if (stage != null) stage.close(); });
        }
    }

    /** {@code bar} alone in a window on the headless screen, and a person at it. */
    private Person show(Parent bar) throws InterruptedException {
        FxWait.onFx(() -> {
            Stage st = new Stage();
            st.setOpacity(0);
            st.setScene(new Scene(new VBox(bar), 700, 200));
            st.setX(100);
            st.setY(100);
            st.show();
            stage = st;
        });
        FxWait.settled();
        person = new Person();
        return person;
    }

    private static Button button(Parent in, String a11y) throws InterruptedException {
        return FxWait.fx(() -> in.lookupAll(".button").stream().filter(n -> a11y.equals(n.getAccessibleText())).map(Button.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("no button \"" + a11y + "\"")));
    }

    @Test
    @Covers({"chats/AccountAlertBar.java:button", "chats/AccountAlertBar.java:cross"})
    void anAlertsFixAndCrossEachTellTheCore() throws Exception {
        Bars.AccountAlert phone = new Bars.AccountAlert(Network.WHATSAPP, "WhatsApp está en Escritorio pero no aquí",
                "WhatsApp tiene la sesión iniciada en Escritorio", "Vincular aquí", "Vincular WhatsApp aquí", "Descartar el aviso de WhatsApp");
        List<Network> fixed = new CopyOnWriteArrayList<>();
        List<Network> dismissed = new CopyOnWriteArrayList<>();
        AccountAlertBar bar = FxWait.fx(() -> new AccountAlertBar(fixed::add, dismissed::add));
        Person p = show(bar);
        FxWait.onFx(() -> bar.show(List.of(phone)));
        FxWait.settled();
        Button fix = button(bar, phone.fixA11y());
        Person.reachable(fix);
        p.press(fix);
        assertEquals(List.of(Network.WHATSAPP), fixed, "the fix tells the core");
        Button cross = button(bar, phone.dismiss());
        Person.reachable(cross);
        p.press(cross);
        assertEquals(List.of(Network.WHATSAPP), dismissed, "the cross tells the core");
    }

    @Test
    @Covers({"UpdateBar.java:download", "UpdateBar.java:later"})
    void theUpdatesDownloadOpensItsPageAndTheCrossDismissesIt() throws Exception {
        Bars.UpdateLine u = new Bars.UpdateLine("Unichat 9.9 está disponible", "Descargar", "Descargar Unichat 9.9", "Más tarde",
                "https://example.org/unichat/9.9");
        List<String> opened = new CopyOnWriteArrayList<>();
        int[] dismissed = {0};
        Parent bar = FxWait.fx(() -> app.unichat.ui.UpdateBars.of(() -> dismissed[0]++, opened::add, u));
        Person p = show(bar);
        Button download = button(bar, u.downloadA11y());
        Person.reachable(download);
        p.press(download);
        assertEquals(List.of(u.address()), opened, "its page opens");
        Button later = button(bar, u.dismiss());
        Person.reachable(later);
        p.press(later);
        assertEquals(1, FxWait.fx(() -> dismissed[0]), "dismissed, told once");
    }

    @Test
    @Covers({"TaskBar.java:b", "TaskBar.java:where"})
    void aTaskBarsButtonTellsTheCoreAndItsChatLinkOpensTheChat() throws Exception {
        List<String> acted = new CopyOnWriteArrayList<>();
        List<String> openedChats = new CopyOnWriteArrayList<>();
        Bars.TaskLine line = new Bars.TaskLine("rest", "sync", null, "Reactivando lo archivado", "", "Familia", "Abrir Familia",
                "!family:demo", "", "1 de 3", "", 0.3, "Reactivando 1 de 3", List.of(new Bars.TaskAction("stop", "Detener", "Detener la reactivación", true)));
        RestBar bar = FxWait.fx(RestBar::new);
        FxWait.onFx(() -> {
            bar.use(new TaskBar.Hands((task, action) -> acted.add(task + ":" + action), openedChats::add));
            bar.show(line);
        });
        Person p = show(bar);
        Button stop = button(bar, "Detener la reactivación");
        Person.reachable(stop);
        p.press(stop);
        assertEquals(List.of("rest:stop"), acted, "the press is told with the line's and the button's ids");
        Node where = FxWait.fx(() -> bar.lookupAll(".hyperlink").stream().filter(n -> n instanceof Hyperlink h && "Familia".equals(h.getText()))
                .findFirst().orElseThrow());
        Person.reachable(where);
        p.press(where);
        assertEquals(List.of("!family:demo"), openedChats, "its chat opens");
    }
}

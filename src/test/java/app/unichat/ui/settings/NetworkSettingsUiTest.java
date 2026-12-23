package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import app.unichat.service.MockChatService;
import app.unichat.settings.Settings;
import javafx.application.Platform;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Redes: options that only make sense for one network (how WhatsApp gets animated stickers). */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class NetworkSettingsUiTest {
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
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage settings = SettingsWindow.current();
            if (settings != null) settings.close();
        });
        Settings.get().set("whatsapp.animatedStickers", null);
    }

    private static ToggleButton option(String text) {
        return (ToggleButton) Present.of(SettingsWindow.current()).getScene().getRoot().lookupAll(".toggle-button").stream()
                .filter(n -> text.equals(n.getAccessibleText())).findFirst().orElseThrow();
    }

    @Test
    void whatsappAnimatedStickersCanGoAsGifOrVideo() throws Exception {
        FxWait.onFx(() -> {
            Stage owner = new Stage();
            owner.setOpacity(0);
            owner.show();
            MockChatService svc = new MockChatService();
            SettingsWindow.show(owner, svc, WindowOfItsOwn.of(svc), () -> { }, () -> { }, id -> { }, t -> { });
            SettingsWindow.select("networks");
        });
        FxWait.until("the WhatsApp options show", () -> option("Enviar stickers animados de WhatsApp como Sticker") != null);
        assertTrue(fx(() -> option("Enviar stickers animados de WhatsApp como Sticker").isSelected()), "sticker by default");
        FxWait.onFx(() -> option("Enviar stickers animados de WhatsApp como GIF").fire());
        assertEquals("GIF", Settings.get().getString("whatsapp.animatedStickers"));
        FxWait.onFx(() -> option("Enviar stickers animados de WhatsApp como Video").fire());
        assertEquals("VIDEO", Settings.get().getString("whatsapp.animatedStickers"));
    }

    /** Every option's name reads whole: never cut ("Borrar fotos y video…") nor squeezed to a letter a line. */
    @Test
    void everyOptionsNameReadsWhole() throws Exception {
        FxWait.onFx(() -> {
            Stage owner = new Stage();
            owner.setOpacity(0);
            owner.show();
            MockChatService svc = new MockChatService();
            SettingsWindow.show(owner, svc, WindowOfItsOwn.of(svc), () -> { }, () -> { }, id -> { }, t -> { });
            SettingsWindow.select("networks");
        });
        FxWait.until("the page shows", () -> !Present.of(SettingsWindow.current()).getScene().getRoot().lookupAll(".settings-label").isEmpty());
        FxWait.settled();
        java.util.List<String> bad = fx(() -> Present.of(SettingsWindow.current()).getScene().getRoot().lookupAll(".settings-label").stream()
                .map(n -> (javafx.scene.control.Label) n)
                .filter(l -> l.isTextTruncated() || l.getWidth() + 1 < longestWord(l))
                .map(l -> l.getText() + " (" + Math.round(l.getWidth()) + " px)").toList());
        assertTrue(bad.isEmpty(), "cut or squeezed: " + bad);
    }

    private static double longestWord(javafx.scene.control.Label l) {
        double widest = 0;
        for (String w : l.getText().split("\\s+")) {
            javafx.scene.text.Text t = new javafx.scene.text.Text(w);
            t.setFont(l.getFont());
            widest = Math.max(widest, t.getLayoutBounds().getWidth());
        }
        return widest;
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}

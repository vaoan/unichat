package app.unichat.ui.settings;

import app.unichat.cloud.DropboxLogin;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.ui.Browser;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Conectar con Dropbox" without the app's key takes the person to the page where they get one: it only said the key
 * was missing, and the address was in the help to be typed by hand.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CloudAppKeyUiTest {
    private final List<String> opened = new CopyOnWriteArrayList<>();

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
    void noKeys() {
        Settings.get().set("cloud.dropboxAppKey", null);
        Settings.get().set("cloud.pcloudClientId", null);
        CloudConnectForm.browser = opened::add;
    }

    @AfterEach
    void theRealBrowserBack() {
        CloudConnectForm.browser = Browser::open;
    }

    @Test
    void connectingDropboxWithoutItsKeyOpensThePageWhereItIsMade() throws Exception {
        List<String> said = press(I18n.t("settings.cloud.connectWith", I18n.t("settings.cloud.service.DROPBOX")));
        assertEquals(List.of(DropboxLogin.APPS), opened);
        assertEquals("https://www.dropbox.com/developers/apps", DropboxLogin.APPS);
        assertTrue(said.contains(I18n.t("settings.cloud.noAppKey.DROPBOX")), "and it says why the page opened: " + said);
    }

    @Test
    void aServiceWithoutSuchAPageOnlySaysTheKeyIsMissing() throws Exception {
        List<String> said = press(I18n.t("settings.cloud.connectWith", I18n.t("settings.cloud.service.PCLOUD")));
        assertEquals(List.of(), opened);
        assertTrue(said.contains(I18n.t("settings.cloud.noAppKey.PCLOUD")), "said: " + said);
    }

    /** Presses the form's button named {@code button}; every text the form shows after it. */
    private static List<String> press(String button) throws InterruptedException {
        return FxWait.<List<String>, RuntimeException>fx(() -> {
            Node form = CloudConnectForm.build(t -> { }, () -> { });
            List<Labeled> texts = new ArrayList<>();
            collect(form, texts);
            texts.stream().filter(n -> button.equals(n.getText())).map(Button.class::cast).findFirst().orElseThrow().fire();
            return texts.stream().map(Labeled::getText).toList();
        });
    }

    private static void collect(Node node, List<Labeled> into) {
        if (node instanceof Labeled l) into.add(l);
        if (node instanceof Parent p) p.getChildrenUnmodifiable().forEach(c -> collect(c, into));
    }
}

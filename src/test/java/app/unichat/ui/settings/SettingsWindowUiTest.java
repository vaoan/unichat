package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ManualLater;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The settings window over the core's pages: what it draws again when the core says something changed. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsWindowUiTest {
    private final MockChatService svc = new MockChatService();
    private final ManualLater later = new ManualLater();
    private final boolean preview = app.unichat.settings.Settings.get().notificationPreview();
    private @Nullable Stage owner;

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
            Stage s = SettingsWindow.current();
            if (s != null) s.close();
            if (owner != null) owner.close();
        });
        app.unichat.settings.Settings.get().setNotificationPreview(preview);
        WindowViews.forget(svc);
    }

    private void open(String page) throws InterruptedException {
        WindowViews.start(svc, WindowStates.inMemory(), later, Clock.system(ZoneId.systemDefault()));
        FxWait.onFx(() -> {
            Stage o = new Stage();
            o.setOpacity(0);
            o.show();
            owner = o;
            SettingsWindow.show(o, svc, WindowOfItsOwn.of(svc), () -> { }, id -> { }, t -> { });
            SettingsWindow.select(page);
        });
        FxWait.settled();
    }

    private static Node centre() {
        return Present.of(((BorderPane) ((BorderPane) Present.of(SettingsWindow.current()).getScene().getRoot()).getCenter()).getCenter());
    }

    /** A page this window still builds itself is never built again on a change: what's typed in it would go. */
    @Test
    void aPageStillBuiltHereStaysOnAChange() throws Exception {
        open("cloud");
        Node before = FxWait.fx(SettingsWindowUiTest::centre);
        app.unichat.settings.Settings.get().setNotificationPreview(!preview);
        later.runAll(); // the core's pause before it tells
        FxWait.settled();
        assertSame(before, FxWait.fx(SettingsWindowUiTest::centre));
    }

    /** A page of the core's shows a change made elsewhere, on the same controls. */
    @Test
    void aCorePageShowsAChangeFromElsewhere() throws Exception {
        app.unichat.settings.Settings.get().setNotificationPreview(true);
        open("notifications");
        Node before = FxWait.fx(SettingsWindowUiTest::centre);
        app.unichat.settings.Settings.get().setNotificationPreview(false);
        later.runAll();
        FxWait.settled();
        FxWait.onFx(() -> {
            assertSame(before, centre());
            CheckBox shown = (CheckBox) ((ScrollPane) centre()).getContent().lookupAll(".switch").stream()
                    .filter(n -> "notifications.preview".equals(n.getProperties().get("settings-item"))).findFirst().orElseThrow();
            assertFalse(shown.isSelected());
        });
        assertEquals("notifications", SettingsWindow.currentPage());
    }
}

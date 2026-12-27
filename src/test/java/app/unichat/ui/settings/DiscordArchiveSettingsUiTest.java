package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.api.Preferences;
import app.unichat.service.DiscordArchive;
import app.unichat.service.DiscordArchiveDemo;
import app.unichat.service.DiscordArchiveTexts;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Redes, Discord, in the Java window: the days an archived server keeps its rooms and "Free space now". */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class DiscordArchiveSettingsUiTest {
    private final DiscordArchiveDemo svc = new DiscordArchiveDemo();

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
        Settings.get().set("discord.archiveDays", null);
        svc.stop();
    }

    private void open() throws InterruptedException {
        FxWait.onFx(() -> {
            Stage owner = new Stage();
            owner.setOpacity(0);
            owner.show();
            SettingsWindow.show(owner, WindowOfItsOwn.of(svc), id -> { });
            SettingsWindow.select("networks");
        });
    }

    private static @Nullable Node said(String a11y) {
        return Present.of(SettingsWindow.current()).getScene().getRoot().lookupAll("*").stream()
                .filter(n -> a11y.equals(n.getAccessibleText()) && n.isVisible()).findFirst().orElse(null);
    }

    @Test
    void theDaysAreChosenFromTheKeyboardOrTheMouseAndKept() throws Exception {
        open();
        String week = I18n.t("settings.networks.discordArchiveAfter", I18n.n("common.days", 7));
        String month = I18n.t("settings.networks.discordArchiveAfter", I18n.n("common.days", 30));
        FxWait.until("the days show", () -> said(month) != null);
        assertTrue(fx(() -> ((ToggleButton) Present.of(said(week))).isSelected()), "seven by default");
        assertTrue(fx(() -> Present.of(said(month)).isFocusTraversable()), "reachable by keyboard");
        FxWait.onFx(() -> ((ToggleButton) Present.of(said(month))).fire());
        FxWait.until("kept", () -> Settings.get().discordArchiveDays() == 30);
        assertEquals(Preferences.DISCORD_ARCHIVE_DAYS.size(), fx(() -> Present.of(said(month)).getParent().getChildrenUnmodifiable().size()));
    }

    @Test
    void freeSpaceNowAsksThenRemoves() throws Exception {
        svc.held = new DiscordArchive.Archived(3, 120);
        open();
        String free = I18n.t("settings.networks.discordFreeA11y");
        FxWait.until("the button shows", () -> said(free) != null);
        assertTrue(fx(() -> said(DiscordArchiveTexts.held(svc.held)) != null), "with what's held");
        assertFalse(fx(() -> Present.of(said(free)).isDisabled()));
        assertTrue(fx(() -> Present.of(said(free)).isFocusTraversable()), "reachable by keyboard");
        FxWait.onFx(() -> ((ButtonBase) Present.of(said(free))).fire());
        String ask = DiscordArchiveTexts.ask(svc.held);
        FxWait.until("it asks first", () -> said(ask) != null);
        assertEquals(0, svc.runs.get());
        String yes = I18n.t("settings.networks.discordFreeYes");
        FxWait.onFx(() -> ((ButtonBase) Present.of(said(yes))).fire());
        FxWait.until("it runs", () -> svc.runs.get() == 1);
        FxWait.until("the page says it's running", () -> said(I18n.t("settings.networks.discordFreeRunning")) != null);
        svc.held = new DiscordArchive.Archived(0, 0);
        Present.of(svc.run).complete(new DiscordArchive.Freed(3, 0));
        FxWait.until("nothing left to free", () -> said(free) != null && Present.of(said(free)).isDisabled());
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}

package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.service.DiscordArchiveDemo;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archiving a whole Discord server from its row's menu shows the core's notice of when its rooms go, read aloud too. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class DiscordArchiveNoticeUiTest {
    private static final String SERVER = "!server:demo";
    private final DiscordArchiveDemo svc = new DiscordArchiveDemo();
    @SuppressWarnings("NullAway.Init") // set by the test before use
    private Scene scene;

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

    @AfterEach
    void closeWindow() throws Exception {
        svc.stop();
        Settings.get().set("discord.archiveDays", null);
        FxWait.onFx(() -> {
            openMenus().forEach(ContextMenu::hide);
            ((Stage) scene.getWindow()).close();
        });
    }

    @Test
    void archivingAWholeServerSaysWhenItsRoomsGo() throws Exception {
        Settings.get().setDiscordArchiveDays(14);
        svc.servers.add(SERVER); // the core counts it a whole server
        scene = FxWait.fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            MainView view = new MainView(svc, stage, () -> { }, url -> { });
            Scene sc = new Scene(view, 1100, 760);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            return sc;
        });
        FxWait.until("the server's row shows", () -> row() != null);
        FxWait.settled();
        FxWait.onFx(() -> Event.fireEvent(Present.of(row()), new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, false, null)));
        FxWait.until("its menu opens", () -> !openMenus().isEmpty());
        FxWait.onFx(() -> {
            MenuItem archive = openMenus().getFirst().getItems().stream()
                    .filter(i -> I18n.t("chatMenu.archive").equals(i.getText())).findFirst().orElseThrow();
            archive.fire();
        });
        String notice = I18n.t("discord.archive.notice", I18n.t("demo.title.server"), I18n.n("common.days", 14));
        FxWait.until("the notice shows", () -> scene.getRoot().lookup(".toast") instanceof Label t && t.isVisible() && notice.equals(t.getText()));
        assertEquals(notice, FxWait.fx(() -> scene.getRoot().lookup(".toast").getAccessibleText()), "a screen reader says it");
        assertTrue(Present.of(svc.chat(SERVER)).archived());
    }

    private @Nullable Node row() {
        return scene.getRoot().lookupAll(".chat-list .list-cell").stream()
                .filter(n -> n instanceof ListCell<?> c && c.getItem() instanceof ChatList.Row r && SERVER.equals(r.id()) && n.isVisible())
                .findFirst().orElse(null);
    }

    private static List<ContextMenu> openMenus() {
        return Window.getWindows().stream().filter(w -> w instanceof ContextMenu && w.isShowing()).map(ContextMenu.class::cast).toList();
    }
}

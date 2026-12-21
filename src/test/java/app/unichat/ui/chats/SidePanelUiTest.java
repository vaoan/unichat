package app.unichat.ui.chats;

import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import app.unichat.ui.desktop.Notifier;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import app.unichat.Present;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Telegram-like side panel: Perfil and Emojis in one panel that switches without closing. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SidePanelUiTest {
    @Test
    void oneSidePanelForProfileAndEmojis() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        MainView[] view = new MainView[1];
        Scene scene = fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            view[0] = new MainView(new MockChatService(), stage, new Notifier(() -> { }, () -> { }, id -> { }, () -> { }), () -> { }, url -> { });
            Scene sc = new Scene(view[0], 1200, 800);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            view[0].openChatId("!family:demo");
            return sc;
        });
        FxWait.until("the chat opens", () -> scene.getRoot().lookup(".composer-input") != null);
        FxWait.settled();
        assertFalse(fx(() -> panel(scene) != null), "closed at first");

        FxWait.onFx(() -> view[0].togglePanel(SidePanel.Tab.PROFILE));
        assertEquals(SidePanel.Tab.PROFILE, fx(() -> shown(scene).current()));
        assertTrue(fx(() -> shown(scene).lookup(".info-pane") != null), "Perfil shows the chat info");

        FxWait.onFx(() -> view[0].showPanel(SidePanel.Tab.EMOJIS));
        assertEquals(SidePanel.Tab.EMOJIS, fx(() -> shown(scene).current()), "switches tab without closing");
        FxWait.until("the list builds its emojis", () -> shown(scene).lookupAll(".emoji-button").stream()
                .anyMatch(n -> n.isVisible() && n.getProperties().containsKey("emoji")));

        FxWait.onFx(() -> {
            // A real one: the list also holds a hidden button that only measures the size.
            Button smile = (Button) shown(scene).lookupAll(".emoji-button").stream()
                    .filter(n -> n.isVisible() && n.getProperties().containsKey("emoji")).findFirst().orElseThrow();
            smile.fire();
        });
        String typed = fx(() -> ((TextArea) scene.getRoot().lookup(".composer-input")).getText());
        assertFalse(typed.isEmpty(), "the emoji went into the message box");

        FxWait.onFx(() -> view[0].togglePanel(SidePanel.Tab.EMOJIS));
        assertFalse(fx(() -> panel(scene) != null), "same button closes it");

        // The composer's one button (the face) opens the media tab used last; Perfil doesn't count.
        FxWait.onFx(() -> {
            view[0].showPanel(SidePanel.Tab.STICKERS);
            view[0].showPanel(SidePanel.Tab.PROFILE);
        });
        FxWait.onFx(() -> view[0].togglePanel(SidePanel.Tab.PROFILE));
        assertEquals(SidePanel.Tab.STICKERS, SidePanel.lastMediaTab());
        FxWait.onFx(() -> {
            scene.getRoot().lookupAll(".icon-button").stream()
                    .filter(n -> "Emojis, stickers y GIFs".equals(n.getAccessibleText())).findFirst()
                    .map(Button.class::cast).orElseThrow().fire();
        });
        assertEquals(SidePanel.Tab.STICKERS, fx(() -> shown(scene).current()), "opens where it was left");
        assertTrue(fx(() -> scene.getRoot().lookupAll(".gif-button").isEmpty()), "no separate GIF button any more");
    }

    @Test
    void stickersTabShowsFavouritesAndSendsThem() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        MockChatService svc = new MockChatService();
        MainView[] view = new MainView[1];
        Scene scene = fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            view[0] = new MainView(svc, stage, new Notifier(() -> { }, () -> { }, id -> { }, () -> { }), () -> { }, url -> { });
            Scene sc = new Scene(view[0], 1200, 800);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            view[0].openChatId("!family:demo");
            // The library persists in the test data dir: make sure it's a favourite, whatever a previous run left.
            if (!view[0].library().isFavorite("mxc://demo/fav")) view[0].library().toggleFavorite(new app.unichat.model.MediaLibrary.Item(
                    app.unichat.model.MediaLibrary.Kind.STICKER, "mxc://demo/fav", "image/png", 160, 160, null));
            return sc;
        });
        FxWait.until("the chat opens", () -> scene.getRoot().lookup(".composer-input") != null);
        FxWait.onFx(() -> view[0].showPanel(SidePanel.Tab.STICKERS));
        FxWait.until("the stickers tab lists its tiles", () -> shown(scene).lookup(".sticker-tile") != null);
        int before = fx(() -> Present.of(svc.chat("!family:demo")).lastPreview().length());
        FxWait.onFx(() -> {
            Node tile = shown(scene).lookup(".sticker-tile");
            assertNotNull(tile, "the favourite is listed");
            assertEquals("Sticker favorito, enviar", tile.getAccessibleText());
            tile.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                    javafx.scene.input.KeyCode.ENTER, false, false, false, false));
        });
        FxWait.until("the sticker is sent", () -> "Sticker".equals(Present.of(svc.chat("!family:demo")).lastPreview()));
        assertEquals("Sticker", fx(() -> Present.of(svc.chat("!family:demo")).lastPreview()), "sent to the open chat");
        assertTrue(before >= 0);

        // Right-click offers to see it big, and that opens it in its own window.
        FxWait.onFx(() -> {
            Node tile = shown(scene).lookup(".sticker-tile");
            var b = tile.localToScreen(tile.getBoundsInLocal());
            tile.fireEvent(new javafx.scene.input.ContextMenuEvent(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                    5, 5, b.getMinX() + 5, b.getMinY() + 5, false, null));
        });
        FxWait.until("the context menu shows", () -> javafx.stage.Window.getWindows().stream()
                .anyMatch(w -> w instanceof javafx.scene.control.ContextMenu));
        javafx.scene.control.MenuItem enlarge = fx(() -> javafx.stage.Window.getWindows().stream()
                .filter(w -> w instanceof javafx.scene.control.ContextMenu).map(w -> (javafx.scene.control.ContextMenu) w)
                .flatMap(m -> m.getItems().stream()).filter(i -> "Ver en grande".equals(i.getText())).findFirst().orElse(null));
        assertNotNull(enlarge, "the menu offers Ver en grande");
        long windows = fx(() -> javafx.stage.Window.getWindows().stream().filter(w -> w instanceof Stage).count());
        FxWait.onFx(() -> {
            enlarge.fire();
            enlarge.getParentPopup().hide();
        });  // as a real click on it does
        FxWait.until("the sticker's window opens", () -> javafx.stage.Window.getWindows().stream()
                .anyMatch(w -> w instanceof Stage s && "Sticker".equals(s.getTitle())));
        Stage big = fx(() -> javafx.stage.Window.getWindows().stream().filter(w -> w instanceof Stage s && "Sticker".equals(s.getTitle()))
                .map(Stage.class::cast).findFirst().orElse(null));
        assertTrue(big != null && fx(() -> javafx.stage.Window.getWindows().stream().filter(w -> w instanceof Stage).count()) > windows,
                "a window shows the sticker");
        FxWait.onFx(Present.of(big)::close);

        // A network that rejects stickers: shown dimmed, with the reason, and nothing is sent.
        FxWait.onFx(() -> {
            app.unichat.model.RoomFeatures gm = app.unichat.model.RoomFeatures.parse(
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"id\":\"gm\",\"file\":{\"m.image\":{\"mime_types\":{\"image/*\":2}}}}"));
            app.unichat.service.ChatChanges.change(svc, "!family:demo", c -> c.setFeatures(gm)); // as a sync brings it: announced, so a window of copies hears it
        });
        FxWait.until("the window heard it", () -> !Present.of(view[0].thread().chat()).features().accepts(app.unichat.model.RoomFeatures.STICKER));
        FxWait.onFx(() -> view[0].showPanel(SidePanel.Tab.STICKERS));
        FxWait.until("the tile tells why it's dimmed",
                () -> shown(scene).lookup(".sticker-tile").getAccessibleText().contains("no acepta stickers"));
        String text = fx(() -> shown(scene).lookup(".sticker-tile").getAccessibleText());
        assertTrue(text.contains("no acepta stickers"), text);
    }

    @Test
    void gifsTabExplainsHowToTurnOnAProvider() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        app.unichat.settings.Settings.get().set("gif.giphy.enabled", null);
        app.unichat.settings.Settings.get().set("gif.klipy.enabled", null);
        MainView[] view = new MainView[1];
        Scene scene = fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            view[0] = new MainView(new MockChatService(), stage, new Notifier(() -> { }, () -> { }, id -> { }, () -> { }), () -> { }, url -> { });
            Scene sc = new Scene(view[0], 1200, 800);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            view[0].openChatId("!family:demo");
            return sc;
        });
        FxWait.until("the chat opens", () -> scene.getRoot().lookup(".composer-input") != null);
        FxWait.onFx(() -> view[0].showPanel(SidePanel.Tab.GIFS));
        FxWait.until("the GIFs tab explains how to turn on a provider", () -> shown(scene).lookupAll(".label").stream()
                .anyMatch(n -> ((javafx.scene.control.Label) n).getText() != null
                        && ((javafx.scene.control.Label) n).getText().contains("Ajustes → GIFs")));
        String text = fx(() -> shown(scene).lookupAll(".label").stream()
                .map(n -> ((javafx.scene.control.Label) n).getText()).reduce("", (a, b) -> a + "\n" + b));
        assertTrue(text.contains("Ajustes → GIFs"), text);
        assertTrue(fx(() -> shown(scene).lookup(".gif-search") != null), "search box is there");
    }

    private static @Nullable SidePanel panel(Scene s) {
        for (Node n : s.getRoot().lookupAll("*")) if (n instanceof SidePanel p && p.getScene() != null) return p;
        return null;
    }

    /** The panel, which the test has opened. */
    private static SidePanel shown(Scene s) {
        return Present.of(panel(s));
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}

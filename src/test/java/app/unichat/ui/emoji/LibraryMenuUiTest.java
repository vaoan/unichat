package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A sticker's or GIF's menu in the panel: its favourite is the core's to keep and to say (review: the window said "removed"). */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LibraryMenuUiTest {
    @Test
    void aFavouriteFromItsMenuIsKeptAndSaidByTheCore(@TempDir Path dir) throws Exception {
        toolkit();
        List<String> toasts = new CopyOnWriteArrayList<>();
        MockChatService svc = new MockChatService();
        try {
            Picks picks = TestPicks.of(svc, new MediaLibrary(dir.resolve("lib.json")), toasts::add);
            MediaLibrary.Item item = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/s", "image/png", 8, 8, null);
            LibraryMenu.Doing nothing = new LibraryMenu.Doing(() -> { }, null, null);
            FxWait.onFx(() -> LibraryMenu.menu(picks, item, null, nothing, new javafx.scene.layout.Pane(), t -> { }).getItems().stream()
                    .filter(i -> I18n.t("message.addFavorite").equals(i.getText())).findFirst().orElseThrow().fire());
            assertTrue(picks.isFavorite(item));
            assertEquals(List.of(I18n.t("library.added", I18n.t("library.kind.sticker"))), toasts, "the core's word, once");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    /** A tile's menu is the core's, drawn as it comes; what the window does it does, the rest the core (review). */
    @Test
    void aStickersMenuIsTheCoresAndTheWindowDoesOnlyItsOwnParts(@TempDir Path dir) throws Exception {
        toolkit();
        MockChatService svc = new MockChatService();
        try {
            Picks picks = TestPicks.of(svc, new MediaLibrary(dir.resolve("lib.json")));
            com.fasterxml.jackson.databind.JsonNode info = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                    "{\"fi.mau.bridged_sticker\":{\"pack_url\":\"https://t.me/addstickers/cats\"}}");
            MediaLibrary.Item item = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/cat", "image/png", 8, 8, info);
            picks.used(item);
            List<String> did = new CopyOnWriteArrayList<>();
            LibraryMenu.Doing doing = new LibraryMenu.Doing(() -> did.add("use"), null, did::add);
            javafx.scene.control.ContextMenu menu = FxWait.fx(() -> LibraryMenu.menu(picks, item, null, doing, new javafx.scene.layout.Pane(), t -> { }));
            List<String> labels = FxWait.fx(() -> menu.getItems().stream().filter(m -> !(m instanceof javafx.scene.control.SeparatorMenuItem))
                    .map(javafx.scene.control.MenuItem::getText).toList());
            assertEquals(picks.menu(item, null).stream().map(Picks.ItemChoice::label).toList(), labels);
            assertEquals(1, FxWait.fx(() -> menu.getItems().stream().filter(m -> m instanceof javafx.scene.control.SeparatorMenuItem).count()),
                    "a line before taking it from the recents");
            FxWait.onFx(() -> fire(menu, I18n.t("library.send")));
            FxWait.onFx(() -> fire(menu, I18n.t("sticker.showSet")));
            assertEquals(List.of("use", "https://t.me/addstickers/cats"), did, "the window's own: the core's value");
            FxWait.onFx(() -> fire(menu, I18n.t("library.removeRecent")));
            FxWait.until("the core took it from the recents", () -> picks.recents(MediaLibrary.Kind.STICKER).isEmpty());
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    private static void fire(javafx.scene.control.ContextMenu menu, String label) {
        menu.getItems().stream().filter(i -> label.equals(i.getText())).findFirst().orElseThrow().fire();
    }

    /** The side panel draws the core's sections, each emoji with the core's name for a screen reader (review: "Emoji " + glyph). */
    @Test
    void thePanelDrawsTheCoresSectionsAndNames(@TempDir Path dir) throws Exception {
        toolkit();
        MockChatService svc = new MockChatService();
        javafx.stage.Stage[] stage = new javafx.stage.Stage[1];
        try {
            Picks picks = TestPicks.of(svc, new MediaLibrary(dir.resolve("lib.json")));
            picks.toggleFavorite(MediaLibrary.emoji("🔥"));
            EmojiGrid.Tab tab = FxWait.fx(() -> {
                EmojiGrid.Tab t = EmojiGrid.panel(picks, e -> { }, e -> { });
                stage[0] = new javafx.stage.Stage();
                stage[0].setOpacity(0);
                stage[0].setScene(new javafx.scene.Scene(t.node(), 340, 500));
                stage[0].show();
                return t;
            });
            javafx.scene.control.ListView<?> list = FxWait.fx(() -> tab.node().lookupAll(".emoji-list").stream()
                    .filter(n -> n instanceof javafx.scene.control.ListView).map(n -> (javafx.scene.control.ListView<?>) n)
                    .findFirst().orElseThrow());
            FxWait.until("laid out", () -> FxWait.fx(() -> !list.getItems().isEmpty()));
            assertEquals(new EmojiRows.Title(I18n.t("library.favorites")), FxWait.fx(() -> list.getItems().get(0)));
            picks.used(MediaLibrary.emoji("🎉"));
            FxWait.settled(); // the change heard and drawn
            assertTrue(FxWait.fx(() -> list.getItems().stream().noneMatch(r -> r instanceof EmojiRows.Emojis e && e.key().startsWith("recents/") && e.emoji().contains("🎉"))),
                    "recents catch up only when the tab is shown again");
            FxWait.onFx(tab.refresh()::run);
            FxWait.until("shown again: the recents caught up",
                    () -> FxWait.fx(() -> list.getItems().stream().anyMatch(r -> r instanceof EmojiRows.Emojis e && e.key().startsWith("recents/") && e.emoji().contains("🎉"))));
            javafx.scene.control.Button fire = FxWait.fx(() -> tab.node().lookupAll(".emoji-button").stream().map(n -> (javafx.scene.control.Button) n)
                    .filter(b -> b.isVisible() && "🔥".equals(b.getProperties().get("emoji"))).findFirst().orElseThrow());
            String said = FxWait.fx(fire::getAccessibleText);
            assertEquals(picks.emoji("🔥").a11y(), said);
            assertNotEquals(I18n.t("emoji.named", "🔥"), said, "its name, not its glyph: " + said);
        } finally {
            FxWait.onFx(() -> { if (stage[0] != null) stage[0].close(); });
            WindowViews.forget(svc);
            svc.stop();
        }
    }
}

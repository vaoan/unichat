package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sticker, GIF and favourites tabs draw the core's tab as it lays it out: its order, its titles, its words for each tile. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MediaTabsUiTest {
    @TempDir Path dir;

    private static final MediaLibrary.Item ONE = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/one", "image/png", 8, 8, null);
    private static final MediaLibrary.Item TWO = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/two", "image/png", 8, 8, null);
    private static final MediaLibrary.Item GIF = new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://demo/gif", "image/gif", 8, 8, null);

    /** In an order no tab would choose itself, with words no tab has: only drawing them shows them. */
    private static final Picks.MediaTab TAB = new Picks.MediaTab(true, List.of("first notice"), List.of(
            new Picks.TileSection("recents", "Later ones", "", List.of(new Picks.Tile(ONE, "say one")), false),
            new Picks.TileSection("favorites", "Kept ones", "under it", List.of(new Picks.Tile(TWO, "say two"), new Picks.Tile(GIF, "say gif")), true)));

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    /** The core's picks, but for the tabs, which are {@link #TAB}. */
    private Picks picks(MockChatService svc) {
        Picks real = TestPicks.of(svc, dir.resolve("lib.json"));
        Map<String, Object> tabs = Map.of("stickerTab", TAB, "gifTab", TAB, "favoritesTab", TAB, "sets", List.of());
        return (Picks) java.lang.reflect.Proxy.newProxyInstance(Picks.class.getClassLoader(), new Class<?>[]{Picks.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, made where its interface was loaded
            Object given = tabs.get(m.getName());
            if (given != null) return given;
            try {
                return m.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static List<String> texts(Parent tab) {
        return tab.lookupAll(".label").stream().map(n -> ((Label) n).getText()).filter(t -> t != null && !t.isEmpty()).toList();
    }

    private static List<String> said(Parent tab, String tiles) {
        return tab.lookupAll(tiles).stream().map(n -> String.valueOf(n.getAccessibleText())).toList();
    }

    private static <T extends Parent> T shown(T tab) {
        Stage s = new Stage();
        s.setOpacity(0);
        s.setScene(new Scene(tab, 500, 600));
        s.show();
        return tab;
    }

    @Test
    void theStickersTabDrawsTheCoresSectionsInItsOrderWithItsWords() throws Exception {
        MockChatService svc = new MockChatService();
        StickerGrid grid = FxWait.fx(() -> {
            StickerGrid g = shown(new StickerGrid(svc, picks(svc), () -> null, t -> { }));
            g.refresh();
            g.applyCss();
            return g;
        });
        List<String> texts = FxWait.fx(() -> texts(grid));
        assertEquals(List.of("first notice", "Later ones", "Kept ones", "under it"), texts.stream()
                .filter(List.of("first notice", "Later ones", "Kept ones", "under it")::contains).toList());
        assertEquals(List.of("say one", "say two", "say gif"), FxWait.fx(() -> said(grid, ".sticker-tile")));
        assertTrue(FxWait.fx(() -> grid.lookupAll(".button").stream().anyMatch(b ->
                app.unichat.support.I18n.t("library.rebuildFavorites").equals(b.getAccessibleText()))), "the section that offers it rebuilds");
        FxWait.onFx(() -> grid.getScene().getWindow().hide());
    }

    @Test
    void theGifsTabDrawsTheCoresSectionsWithItsWords() throws Exception {
        MockChatService svc = new MockChatService();
        GifGrid grid = FxWait.fx(() -> {
            GifGrid g = shown(new GifGrid(svc, picks(svc), () -> null, t -> { }));
            g.refresh();
            g.applyCss();
            return g;
        });
        assertTrue(FxWait.fx(() -> texts(grid)).containsAll(List.of("first notice", "Later ones", "Kept ones", "under it")));
        assertEquals(List.of("say one", "say two", "say gif"), FxWait.fx(() -> said(grid, ".gif-tile")));
        assertFalse(FxWait.fx(() -> grid.lookupAll(".button").stream().anyMatch(b ->
                app.unichat.support.I18n.t("library.rebuildFavorites").equals(b.getAccessibleText()))), "GIFs have no rebuild");
        FxWait.onFx(() -> grid.getScene().getWindow().hide());
    }

    @Test
    void theFavouritesTabDrawsEachKindsTileAsTheCoreSaysIt() throws Exception {
        MockChatService svc = new MockChatService();
        Picks picks = picks(svc);
        FavoritesPane pane = FxWait.fx(() -> {
            StickerGrid stickers = new StickerGrid(svc, picks, () -> null, t -> { });
            GifGrid gifs = new GifGrid(svc, picks, () -> null, t -> { });
            FavoritesPane f = shown(new FavoritesPane(picks, stickers, gifs, e -> { }, t -> { }));
            f.refresh();
            f.applyCss();
            return f;
        });
        assertTrue(FxWait.fx(() -> texts(pane)).containsAll(List.of("first notice", "Later ones", "Kept ones")));
        assertEquals(List.of("say one", "say two"), FxWait.fx(() -> said(pane, ".sticker-tile")));
        assertEquals(List.of("say gif"), FxWait.fx(() -> said(pane, ".gif-tile")), "a GIF's tile is the GIF tab's");
        FxWait.onFx(() -> pane.getScene().getWindow().hide());
    }
}

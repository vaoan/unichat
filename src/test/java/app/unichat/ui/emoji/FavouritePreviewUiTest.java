package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.codec.StickerPreviews;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MediaStandIns;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A favourite's tile draws the very small preview the core keeps of it at once, before its whole sticker is read, and
 * the whole sticker takes its place once it is; a tile without one asks for none.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FavouritePreviewUiTest {
    @TempDir Path dir;

    private static final MediaLibrary.Item FAV = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://preview-test/fav", "image/png", 120, 120, null);
    private static final MediaLibrary.Item SET = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://preview-test/set", "image/png", 120, 120, null);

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

    private Path png(String name, int side) throws IOException {
        Path p = dir.resolve(name);
        ImageIO.write(new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB), "png", p.toFile());
        return p;
    }

    /** The core's picks, its tab {@code which} ({@code stickerTab}, {@code gifTab}) being {@code tab}. */
    private static Picks picks(MockChatService svc, Path lib, String which, Picks.MediaTab tab) {
        Picks real = TestPicks.of(svc, lib);
        return (Picks) java.lang.reflect.Proxy.newProxyInstance(Picks.class.getClassLoader(), new Class<?>[]{Picks.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, made where its interface was loaded
            if (m.getName().equals(which)) return tab;
            try {
                return m.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static @Nullable Image imageOf(javafx.scene.Parent grid, String tiles, String said) {
        return grid.lookupAll(tiles).stream().filter(t -> said.equals(t.getAccessibleText()))
                .map(t -> (ImageView) t.lookup(".image-view")).findFirst().map(ImageView::getImage).orElse(null);
    }

    @Test
    void aFavouritesTileShowsItsPreviewBeforeItsWholeStickerThenTheWholeOne() throws Exception {
        Path preview = png("preview.png", 40);
        Path whole = png("whole.png", 120);
        CompletableFuture<Path> coming = new CompletableFuture<>();
        List<String> previewsAsked = new CopyOnWriteArrayList<>();
        MockChatService svc = service(coming, preview, previewsAsked);
        Picks.MediaTab tab = new Picks.MediaTab(true, List.of(), List.of(new Picks.TileSection("favorites", "Kept", "", List.of(
                new Picks.Tile(FAV, "say fav", MediaStandIns.tile(FAV), FAV.url()),
                new Picks.Tile(SET, "say set", MediaStandIns.tile(SET), null)), true)), "", List.of());
        StickerGrid grid = FxWait.fx(() -> {
            StickerGrid g = new StickerGrid(svc, picks(svc, dir.resolve("lib.json"), "stickerTab", tab), () -> null, t -> { });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(g, 500, 600));
            s.show();
            g.refresh();
            return g;
        });

        FxWait.until("the preview shows", () -> FxWait.fx(() -> imageOf(grid, ".sticker-tile", "say fav")) != null);
        assertTrue(app.unichat.Present.of(FxWait.fx(() -> imageOf(grid, ".sticker-tile", "say fav"))).getWidth() <= StickerPreviews.SIDE, "the preview, the whole sticker not being here");
        assertEquals(List.of(FAV.url()), previewsAsked, "only the tile the core gave a preview asks for one");

        coming.complete(whole);
        FxWait.until("the whole sticker takes its place", () -> {
            Image now = FxWait.fx(() -> imageOf(grid, ".sticker-tile", "say fav"));
            return now != null && now.getWidth() > StickerPreviews.SIDE;
        });
        FxWait.onFx(() -> grid.getScene().getWindow().hide());
    }

    /** A service whose whole pictures are {@code coming} and whose previews are {@code preview}, saying which were asked. */
    private static MockChatService service(CompletableFuture<Path> coming, Path preview, List<String> previewsAsked) {
        return new MockChatService() {
            @Override
            public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
                return coming; // the whole picture isn't here yet
            }

            @Override
            public CompletableFuture<Path> preview(String url) {
                previewsAsked.add(url);
                return CompletableFuture.completedFuture(preview);
            }
        };
    }

    @Test
    void aFavouriteGifsTileShowsItsPreviewBeforeTheWholeGifThenTheWholeOne() throws Exception {
        Path preview = png("preview.png", 40);
        Path whole = png("whole.png", 120);
        CompletableFuture<Path> coming = new CompletableFuture<>();
        List<String> previewsAsked = new CopyOnWriteArrayList<>();
        MockChatService svc = service(coming, preview, previewsAsked);
        MediaLibrary.Item gif = new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://preview-test/gif", "image/png", 120, 120, null);
        Picks.MediaTab tab = new Picks.MediaTab(true, List.of(), List.of(new Picks.TileSection("favorites", "Kept", "", List.of(
                new Picks.Tile(gif, "say gif", MediaStandIns.tile(gif), gif.url())), false)), "", List.of());
        GifGrid grid = FxWait.fx(() -> {
            GifGrid g = new GifGrid(svc, picks(svc, dir.resolve("lib.json"), "gifTab", tab), () -> null, t -> { });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(g, 500, 600));
            s.show();
            g.refresh();
            return g;
        });

        FxWait.until("the preview shows", () -> FxWait.fx(() -> imageOf(grid, ".gif-tile", "say gif")) != null);
        assertTrue(app.unichat.Present.of(FxWait.fx(() -> imageOf(grid, ".gif-tile", "say gif"))).getWidth() <= StickerPreviews.SIDE, "the preview");
        assertEquals(List.of(gif.url()), previewsAsked);
        coming.complete(whole);
        FxWait.until("the whole GIF takes its place", () -> {
            Image now = FxWait.fx(() -> imageOf(grid, ".gif-tile", "say gif"));
            return now != null && now.getWidth() > StickerPreviews.SIDE;
        });
        FxWait.onFx(() -> grid.getScene().getWindow().hide());
    }
}

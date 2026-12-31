package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.CopiesMock;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Favourites saved on another computer: their addresses are that computer's server's, so their tiles fail or never
 * load until the cloud brings their own copies. Once the core says the copies came, the core's tiles are others and the
 * window draws them again, from the copies, without a restart; a redraw before never asks the foreign address again.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FavouriteCopyArrivedUiTest {
    @TempDir Path dir;

    /** Its address there failed here. */
    private static final MediaLibrary.Item FAILED = new MediaLibrary.Item(MediaLibrary.Kind.STICKER,
            "mxc://media-telegram.localhost/de-otro-equipo", "image/png", 120, 120, null);
    /** Its address there is still being asked here when the copy comes. */
    private static final MediaLibrary.Item LOADING = new MediaLibrary.Item(MediaLibrary.Kind.STICKER,
            "mxc://localhost/tambien-de-otro", "image/png", 120, 120, null);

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

    /**
     * A service whose favourites have their copy once {@code copy} is set, the media being it; before, {@link #FAILED}'s
     * address fails (any but {@link #LOADING}'s, which never answers). {@code asked} counts the failed asks.
     */
    private static CopiesMock service(AtomicReference<@Nullable Path> copy, AtomicInteger asked) {
        return new CopiesMock() {
            @Override
            public CompletableFuture<Path> media(@Nullable String url, int width, int height, java.util.function.DoubleConsumer progress) {
                Path p = copy.get();
                if (p != null) return CompletableFuture.completedFuture(p);
                if (!LOADING.url().equals(url)) {
                    asked.incrementAndGet();
                    return CompletableFuture.failedFuture(new java.io.IOException("not on this server"));
                }
                return new CompletableFuture<>(); // still being asked
            }

            @Override
            public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
                return media(url, width, height, x -> { });
            }

            @Override
            public CompletableFuture<Path> sticker(@Nullable String url, java.util.function.DoubleConsumer progress) {
                return media(url, 0, 0, progress);
            }

            @Override
            public boolean hasCopy(String url) {
                return copy.get() != null;
            }
        };
    }

    private static boolean drawn(javafx.scene.Parent pane) {
        return pane.lookupAll(".sticker-tile").stream().allMatch(t -> {
            ImageView v = (ImageView) t.lookup(".image-view");
            return v != null && v.getImage() != null && !v.getImage().isError() && v.getImage().getWidth() > 0;
        }) && pane.lookupAll(".sticker-tile").size() == 2;
    }

    /** {@code pane}'s tiles now. FX thread. */
    private static java.util.List<javafx.scene.Node> tiles(javafx.scene.Parent pane) throws InterruptedException {
        return FxWait.fx(() -> java.util.List.copyOf(pane.lookupAll(".sticker-tile")));
    }

    /** Whether {@code pane} has tiles and none of them is one of {@code before}: drawn again. FX thread. */
    private static boolean anew(javafx.scene.Parent pane, java.util.List<javafx.scene.Node> before) {
        var now = pane.lookupAll(".sticker-tile");
        return !now.isEmpty() && now.stream().noneMatch(before::contains);
    }

    private static boolean failed(javafx.scene.Parent pane) {
        return pane.lookupAll(".sticker-tile").stream().anyMatch(t -> t.lookup(".media-retry") != null);
    }

    @Test
    void favouritesTilesThatFailedOrStillLoadAreDrawnOnceTheirCopiesCome() throws Exception {
        Path png = dir.resolve("copy.png");
        ImageIO.write(new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        AtomicReference<@Nullable Path> copy = new AtomicReference<>();
        AtomicInteger asked = new AtomicInteger();
        CopiesMock svc = service(copy, asked);
        MediaLibrary library = new MediaLibrary(dir.resolve("lib.json"));
        library.toggleFavorite(FAILED);
        library.toggleFavorite(LOADING);
        Picks picks = TestPicks.of(svc, library);
        FavoritesPane pane = FxWait.fx(() -> {
            StickerGrid stickers = new StickerGrid(svc, picks, () -> null, t -> { });
            GifGrid gifs = new GifGrid(svc, picks, () -> null, t -> { });
            FavoritesPane p = new FavoritesPane(picks, stickers, gifs, e -> { }, t -> { });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(p, 500, 600));
            s.show();
            p.refresh();
            return p;
        });
        try {
            FxWait.until("one tile fails: its address is another computer's", () -> FxWait.fx(() -> failed(pane)));
            int before = asked.get();
            FxWait.onFx(pane::refresh);
            FxWait.onFx(pane::refresh);
            assertEquals(before, asked.get(), "a redraw with no copy come never asks the foreign address again");

            java.util.List<javafx.scene.Node> failedTiles = tiles(pane);
            copy.set(png); // the cloud brought their copies
            svc.copiesArrived(java.util.Set.of("one.png", "two.png"));
            // The tiles drawn again first: the core's news reaches the tab two turns of the UI thread later, and the
            // failed tile still there passed for "failed again" (now and then on CI).
            FxWait.until("the tiles drawn again", () -> FxWait.fx(() -> anew(pane, failedTiles)));
            FxWait.until("drawn from the copies, or failed again", () -> FxWait.fx(() -> drawn(pane) || failed(pane)));
            assertTrue(FxWait.fx(() -> drawn(pane)), "both drawn from their copies");
        } finally {
            FxWait.onFx(() -> pane.getScene().getWindow().hide());
        }
    }

    /** A favourite suggested by its emoji is drawn again from its copy too, once the copy comes. */
    @Test
    void aSuggestedFavouriteThatFailedIsDrawnOnceItsCopyComes() throws Exception {
        Path png = dir.resolve("copy.png");
        ImageIO.write(new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        AtomicReference<@Nullable Path> copy = new AtomicReference<>();
        CopiesMock svc = service(copy, new AtomicInteger());
        String chat = svc.chats().stream().filter(c -> c.features().accepts(app.unichat.model.RoomFeatures.STICKER))
                .findFirst().orElseThrow().id();
        var info = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        info.putObject("fi.mau.bridged_sticker").put("emoji", "😂");
        MediaLibrary library = new MediaLibrary(dir.resolve("lib.json"));
        // an address of its own: what a picture's address drew is kept for the run, beyond this test
        library.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://media-telegram.localhost/sugerido", "image/png", 120, 120, info));
        app.unichat.api.Core.preferences().setSuggestStickers(true); // whatever a test before left
        Picks picks = TestPicks.of(svc, library);
        javafx.scene.Parent row = FxWait.fx(() -> {
            StickerGrid grid = new StickerGrid(svc, picks, () -> svc.chat(chat), t -> { });
            StickerSuggestions s = new StickerSuggestions(grid, picks, new javafx.beans.property.SimpleStringProperty("😂"), () -> chat,
                    () -> () -> { });
            javafx.scene.control.ScrollPane p = (javafx.scene.control.ScrollPane) s.node();
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(new javafx.scene.layout.StackPane(p), 500, 200));
            stage.show();
            s.refresh();
            return (javafx.scene.Parent) p.getContent(); // its row of tiles, drawn or not yet shown
        });
        try {
            FxWait.until("the favourite is suggested", () -> FxWait.fx(() -> !row.lookupAll(".sticker-tile").isEmpty()));
            FxWait.until("the suggestion fails: its address is another computer's", () -> FxWait.fx(() -> failed(row)));
            java.util.List<javafx.scene.Node> before = tiles(row);
            copy.set(png);
            svc.copiesArrived(java.util.Set.of("one.png"));
            FxWait.until("the tile drawn again", () -> FxWait.fx(() -> anew(row, before))); // as above: not the failed one
            FxWait.until("drawn from the copy, or failed again", () -> FxWait.fx(() -> drawnOne(row) || failed(row)));
            assertTrue(FxWait.fx(() -> drawnOne(row)), "drawn from its copy");
        } finally {
            FxWait.onFx(() -> row.getScene().getWindow().hide());
        }
    }

    private static boolean drawnOne(javafx.scene.Parent pane) {
        return pane.lookupAll(".sticker-tile").stream().anyMatch(t -> {
            ImageView v = (ImageView) t.lookup(".image-view");
            return v != null && v.getImage() != null && !v.getImage().isError() && v.getImage().getWidth() > 0;
        }) && !failed(pane);
    }
}

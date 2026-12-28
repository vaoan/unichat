package app.unichat.ui.emoji;

import app.unichat.ui.media.AnimatedImage;
import app.unichat.ui.media.MessageMedia;
import app.unichat.ui.FxWait;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import java.io.IOException;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import org.jspecify.annotations.Nullable;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Changing chats doesn't load the stickers again. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MediaTilesUiTest {
    @TempDir Path dir;
    private final AtomicInteger asked = new AtomicInteger();
    private MediaLibrary library;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it on the FX thread
    private StickerGrid grid;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it on the FX thread
    private Stage stage;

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

    private MediaLibrary.Item sticker(String name) throws IOException {
        Path f = dir.resolve(name + ".png");
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", f.toFile());
        return new MediaLibrary.Item(MediaLibrary.Kind.STICKER, f.toUri().toString(), "image/png", 8, 8, null);
    }

    @BeforeEach
    void open() throws Exception {
        library = new MediaLibrary(dir.resolve("lib.json"));
        library.toggleFavorite(sticker("uno"));
        library.toggleFavorite(sticker("dos"));
        MockChatService mock = new MockChatService();
        app.unichat.service.ChatService svc = (app.unichat.service.ChatService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{app.unichat.service.ChatService.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    if (m.getName().equals("media")) asked.incrementAndGet();
                    return m.invoke(mock, args);
                });
        FxWait.onFx(() -> {
            grid = new StickerGrid(svc, TestPicks.of(svc, library), () -> null, t -> { });
            stage = new Stage();
            stage.setScene(new Scene(grid, 400, 400));
            stage.show();
            grid.refresh();
        });
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(stage::close);
    }

    private List<Node> tiles() throws InterruptedException {
        return fx(() -> ((VBox) grid.getContent()).getChildren().stream().filter(FlowPane.class::isInstance).findFirst()
                .map(g -> List.copyOf(((FlowPane) g).getChildren())).orElseThrow());
    }

    @Test
    void refreshingKeepsTheTilesAndAsksForNothing() throws Exception {
        List<Node> before = tiles();
        int loads = asked.get();
        FxWait.onFx(grid::refresh);
        assertEquals(loads, asked.get(), "nothing asked again");
        assertSame(before.get(0), tiles().get(0));
        assertSame(before.get(1), tiles().get(1));
    }

    @Test
    void aNewFavouriteOnlyLoadsItself() throws Exception {
        List<Node> before = tiles();
        int loads = asked.get();
        MediaLibrary.Item tres = sticker("tres");
        FxWait.onFx(() -> library.toggleFavorite(tres));
        FxWait.until("a third tile", () -> tiles().size() >= 3);
        FxWait.settled(); // whatever the new favourite set off has run
        assertEquals(3, tiles().size());
        assertTrue(tiles().containsAll(before));
        assertTrue(asked.get() - loads <= 2, "thumbnail and original of that one: " + (asked.get() - loads));
    }

    @Test
    void whatsDecodedShowsAtOnce() throws Exception {
        MediaLibrary.Item item = sticker("cuatro");
        Path file = Path.of(java.net.URI.create(item.url()));
        assertTrue(Files.exists(file));
        AnimatedImage.Frames frames = AnimatedImage.decodePlain(file, 100, 100);
        MockChatService svc = new MockChatService();
        ImageView shown = fx(() -> {
            ImageView v = new ImageView();
            var _ = MessageMedia.loadMedia(svc, v, app.unichat.service.MediaStandIns.tile(item), 100, 100);
            assertSame(frames.images().get(0), v.getImage(), "on this very call");
            return v;
        });
        assertNotNull(shown);
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}

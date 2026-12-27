package app.unichat.ui.emoji;

import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.RoomFeatures;
import app.unichat.model.StickerPack;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The Stickers tab's button beside "Favoritos" brings each favourite from its set as it is now, and says how many. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FavoritesRebuildUiTest {
    private static final String SET = "https://t.me/addstickers/FluxAnimation";
    @TempDir Path dir;
    private final List<String> toasts = new CopyOnWriteArrayList<>();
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

    private static MediaLibrary.Item sticker(String url, String mime) throws JsonProcessingException {
        JsonNode info = new ObjectMapper().readTree("{\"mimetype\":\"" + mime
                + "\",\"fi.mau.bridged_sticker\":{\"network\":\"telegram\",\"id\":\"5\",\"pack_url\":\"" + SET + "\"}}");
        return new MediaLibrary.Item(MediaLibrary.Kind.STICKER, url, mime, 256, 256, info);
    }

    @AfterEach
    void close() throws Exception {
        if (stage != null) FxWait.onFx(stage::close);
    }

    /**
     * At start the bridge isn't ready and every set fails; each change of an account tried them all again at once (11
     * failures in a minute, each set asked of Telegram sticker by sticker). By itself it tries again only 10 minutes on.
     */
    @Test
    void byItselfAFailedRebuildWaitsBeforeTryingAgain() throws Exception {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        MockChatService mock = new MockChatService();
        ChatService svc = (ChatService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ChatService.class}, (p, m, args) -> switch (m.getName()) { // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    case "freshStickerPack" -> {
                        asked.incrementAndGet();
                        yield CompletableFuture.failedFuture(new IllegalStateException("the bridge isn't ready"));
                    }
                    case "stickerPacks" -> CompletableFuture.completedFuture(List.of());
                    default -> m.invoke(mock, args);
                });
        MediaLibrary library = new MediaLibrary(dir.resolve("lib.json"));
        library.toggleFavorite(sticker("mxc://media-telegram.localhost/old", "image/gif"));
        app.unichat.settings.Settings.get().setFavoritesRebuilt(false);
        List<app.unichat.model.Account> telegram = List.of(new app.unichat.model.Account("telegram:1", app.unichat.model.Network.TELEGRAM,
                "yo", app.unichat.model.AccountStatus.CONNECTED, null));
        var _ = FxWait.fx(() -> new StickerGrid(svc, TestPicks.of(svc, library, toasts::add), () -> null, toasts::add));

        app.unichat.service.picks.Picking picking = app.unichat.service.WindowViews.ofItsOwn(svc).composing().picking();
        picking.rebuildOnce(!telegram.isEmpty());
        FxWait.until("tried", () -> asked.get() == 1);
        FxWait.settled();
        picking.rebuildOnce(!telegram.isEmpty());
        FxWait.settled();

        assertEquals(1, asked.get(), "not again at once");
        assertFalse(app.unichat.settings.Settings.get().favoritesRebuilt());
    }

    @Test
    void theButtonBesideFavouritesRebuildsThemFromTheirSets() throws Exception {
        MediaLibrary.Item now = sticker("mxc://media-telegram.localhost/new", "video/webm");
        MockChatService mock = new MockChatService();
        Chat chat = mock.chats().stream().filter(c -> c.features().accepts(RoomFeatures.STICKER)).findFirst().orElseThrow();
        ChatService svc = (ChatService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ChatService.class}, (p, m, args) -> switch (m.getName()) { // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    case "freshStickerPack" -> CompletableFuture.completedFuture(new StickerPack("Flux", SET, List.of(now)));
                    case "stickerPacks" -> CompletableFuture.completedFuture(List.of());
                    default -> m.invoke(mock, args);
                });
        MediaLibrary library = new MediaLibrary(dir.resolve("lib.json"));
        library.toggleFavorite(sticker("mxc://media-telegram.localhost/old", "image/gif"));
        StickerGrid grid = FxWait.fx(() -> {
            StickerGrid g = new StickerGrid(svc, TestPicks.of(svc, library, toasts::add), () -> chat, toasts::add);
            stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(g, 400, 600));
            stage.show();
            g.refresh();
            return g;
        });

        Button rebuild = FxWait.fx(() -> (Button) grid.lookupAll(".button").stream()
                .filter(n -> "Actualizar los favoritos desde sus sets".equals(n.getAccessibleText())).findFirst().orElseThrow());
        FxWait.onFx(rebuild::fire);

        FxWait.until("rebuilt", () -> toasts.contains("1 favorito actualizado"));
        assertEquals(List.of(now.url()), library.favorites(MediaLibrary.Kind.STICKER).stream().map(MediaLibrary.Item::url).toList());
    }
}

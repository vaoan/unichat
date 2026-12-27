package app.unichat.ui.emoji;

import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.RoomFeatures;
import app.unichat.model.StickerPack;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import java.io.IOException;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;
import app.unichat.Present;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram's sticker sets in the Stickers tab: the person's own sets, each asked of the core as it opens, its stickers
 * sent like a favourite, redrawn when the core says the set changed; and a set opened from one of its stickers, though
 * it isn't one of theirs.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StickerSetsUiTest {
    private static final String GATITOS = "https://t.me/addstickers/gatitos";
    private static final String PERROS = "https://t.me/addstickers/perros_2";

    @TempDir Path dir;
    private final AtomicInteger fetched = new AtomicInteger();
    private final List<MediaLibrary.Item> sent = new CopyOnWriteArrayList<>();
    /** Gatitos as the core has it now (a test adds a sticker to it). */
    private final java.util.concurrent.atomic.AtomicReference<StickerPack> gatitosNow = new java.util.concurrent.atomic.AtomicReference<>();
    /** The next answer for Gatitos, held by the test until it completes it (an answer on its way); null: at once. */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable CompletableFuture<StickerPack>> held = new java.util.concurrent.atomic.AtomicReference<>();

    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it on the FX thread
    private StickerGrid grid;
    private ChatService svc;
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

    private StickerPack pack(String title, String url, String... names) throws IOException {
        List<MediaLibrary.Item> items = new java.util.ArrayList<>();
        for (String n : names) {
            Path f = dir.resolve(n + ".png");
            ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", f.toFile());
            items.add(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, f.toUri().toString(), "image/png", 8, 8, null));
        }
        return new StickerPack(title, url, items);
    }

    @BeforeEach
    void open() throws Exception {
        gatitosNow.set(pack("Gatitos", GATITOS, "g1", "g2"));
        StickerPack perros = pack("Perros_y_gatos", PERROS, "p1");
        MockChatService mock = new MockChatService();
        Chat chat = mock.chats().stream().filter(c -> c.features().accepts(RoomFeatures.STICKER)).findFirst().orElseThrow();
        svc = (ChatService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ChatService.class}, (p, m, args) -> switch (m.getName()) { // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    case "stickerPacks" -> CompletableFuture.completedFuture(List.of(new StickerPack.Ref("Gatitos", GATITOS)));
                    case "stickerPack" -> {
                        fetched.incrementAndGet();
                        CompletableFuture<StickerPack> onItsWay = GATITOS.equals(args[0]) ? held.getAndSet(null) : null;
                        if (onItsWay != null) yield onItsWay;
                        yield CompletableFuture.completedFuture(GATITOS.equals(args[0]) ? gatitosNow.get() : perros);
                    }

                    case "sendSticker" -> {
                        sent.add((MediaLibrary.Item) args[1]);
                        yield CompletableFuture.completedFuture(null);
                    }
                    default -> m.invoke(mock, args);
                });
        MediaLibrary library = new MediaLibrary(dir.resolve("lib.json"));
        FxWait.onFx(() -> {
            grid = new StickerGrid(svc, TestPicks.of(svc, library), () -> chat, t -> { });
            stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(grid, 400, 600));
            stage.show();
            grid.refresh();
        });
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(stage::close);
    }

    private List<Node> content() throws InterruptedException {
        return FxWait.fx(() -> List.copyOf(((VBox) grid.getContent()).getChildren()));
    }

    private @Nullable Button set(String title) throws InterruptedException {
        return (Button) content().stream().filter(n -> n instanceof Button b && b.getText().equals(title)).findFirst().orElse(null);
    }

    /** The stickers shown under {@code title}'s header, if it's open. */
    private List<Node> stickersOf(String title) throws InterruptedException {
        List<Node> c = content();
        int i = c.indexOf(set(title));
        return i >= 0 && i + 1 < c.size() && c.get(i + 1) instanceof FlowPane f ? FxWait.fx(() -> List.copyOf(f.getChildren())) : List.of();
    }

    @Test
    void yourSetsOpenOnDemandAndTheirStickersAreSent() throws Exception {
        FxWait.until("your set listed", () -> set("Gatitos") != null);
        assertEquals(0, fetched.get(), "closed: nothing fetched");
        assertTrue(stickersOf("Gatitos").isEmpty());
        FxWait.onFx(() -> Present.of(set("Gatitos")).fire());
        FxWait.until("its stickers", () -> stickersOf("Gatitos").size() == 2);
        Node first = stickersOf("Gatitos").get(0);
        assertTrue(FxWait.fx(first::getAccessibleText).contains("Gatitos"), FxWait.fx(first::getAccessibleText));
        FxWait.onFx(() -> {
            Event.fireEvent(first, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
        FxWait.until("sent", () -> sent.size() == 1);
        assertTrue(sent.get(0).url().endsWith("g1.png"));
        FxWait.onFx(() -> Present.of(set("Gatitos")).fire());
        FxWait.until("closed again", () -> stickersOf("Gatitos").isEmpty());
        FxWait.onFx(() -> Present.of(set("Gatitos")).fire());
        FxWait.until("open again", () -> stickersOf("Gatitos").size() == 2);
        assertEquals(2, fetched.get(), "asked of the core again as it opened: the core answers from memory");
    }

    @Test
    void aSetOpenShowsTheStickersTheCoreSaysWereAddedWithoutReopening() throws Exception {
        FxWait.until("your set listed", () -> set("Gatitos") != null);
        FxWait.onFx(() -> Present.of(set("Gatitos")).fire());
        FxWait.until("its stickers", () -> stickersOf("Gatitos").size() == 2);
        gatitosNow.set(pack("Gatitos", GATITOS, "g1", "g2", "g3"));
        CompletableFuture.runAsync(() -> app.unichat.service.WindowViews.ofItsOwn(svc).composing().picking().packChanged(GATITOS)).get(); // the core tells on a thread of its own
        FxWait.until("the sticker added, the set still open", () -> stickersOf("Gatitos").size() == 3);
        assertEquals(2, fetched.get(), "asked of the core again once");
    }

    @Test
    void aChangeToldWhileTheSetIsAskedForAsksAgainOnceTheOlderAnswerLands() throws Exception {
        FxWait.until("your set listed", () -> set("Gatitos") != null);
        CompletableFuture<StickerPack> older = new CompletableFuture<>();
        held.set(older);
        StickerPack before = gatitosNow.get();
        FxWait.onFx(() -> Present.of(set("Gatitos")).fire());
        FxWait.until("asked", () -> fetched.get() == 1);
        gatitosNow.set(pack("Gatitos", GATITOS, "g1", "g2", "g3"));
        app.unichat.service.WindowViews.ofItsOwn(svc).composing().picking().packChanged(GATITOS);
        older.complete(before);
        FxWait.until("the set as it is now", () -> stickersOf("Gatitos").size() == 3);
        assertEquals(2, fetched.get());
    }

    @Test
    void aSetOpenedFromOneOfItsStickersShowsThoughItIsntYours() throws Exception {
        FxWait.onFx(() -> grid.showPack(PERROS));
        FxWait.until("that set, open, under its own name", () -> stickersOf("Perros_y_gatos").size() == 1);
        Button head = Present.of(set("Perros_y_gatos"));
        assertFalse(FxWait.fx(head::isMnemonicParsing), "its underscores are shown, not taken as a shortcut");
        assertNotNull(set("Gatitos"), "yours are still there");
    }
}

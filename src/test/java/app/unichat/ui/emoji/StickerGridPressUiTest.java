package app.unichat.ui.emoji;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.RoomFeatures;
import app.unichat.model.StickerPack;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Stickers tab's own buttons, pressed as a person does: a set's header opens and closes it, and favourites are rebuilt. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StickerGridPressUiTest {
    private static final String GATITOS = "https://t.me/addstickers/gatitos";
    private static final String FLUX = "https://t.me/addstickers/FluxAnimation";

    @TempDir Path dir;
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private @Nullable StickerGrid grid;
    private @Nullable Stage stage;
    private @Nullable Person person;
    private @Nullable MediaLibrary library;
    /** The same sticker of Telegram's set (its id), as the set has it now. */
    private final MediaLibrary.Item fresh = sticker("mxc://media-telegram.localhost/new", "video/webm");

    private static MediaLibrary.Item sticker(String url, String mime) {
        try {
            return new MediaLibrary.Item(MediaLibrary.Kind.STICKER, url, mime, 256, 256, new ObjectMapper().readTree("{\"mimetype\":\"" + mime
                    + "\",\"fi.mau.bridged_sticker\":{\"network\":\"telegram\",\"id\":\"5\",\"pack_url\":\"" + FLUX + "\"}}"));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static StickerPack gatitos() {
        return new StickerPack("Gatitos", GATITOS, List.of(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://test/g1.png", "image/png", 8, 8, null),
                new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://test/g2.png", "image/png", 8, 8, null)));
    }

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        MockChatService mock = new MockChatService();
        Chat chat = mock.chats().stream().filter(c -> c.features().accepts(RoomFeatures.STICKER)).findFirst().orElseThrow();
        ChatService svc = (ChatService) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ChatService.class}, (p, m, args) -> switch (m.getName()) { // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                    case "stickerPacks" -> CompletableFuture.completedFuture(List.of(new StickerPack.Ref("Gatitos", GATITOS)));
                    case "stickerPack" -> CompletableFuture.completedFuture(gatitos());
                    case "freshStickerPack" -> CompletableFuture.completedFuture(new StickerPack("Flux", FLUX, List.of(fresh)));
                    default -> m.invoke(mock, args);
                });
        MediaLibrary lib = new MediaLibrary(dir.resolve("lib.json"));
        // A favourite from Telegram's set, as it was: the tab offers to bring it again from its set.
        lib.toggleFavorite(sticker("mxc://media-telegram.localhost/old", "image/gif"));
        library = lib;
        FxWait.onFx(() -> {
            StickerGrid g = new StickerGrid(svc, TestPicks.of(svc, lib, toasts::add), () -> chat, toasts::add);
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(g, 400, 700));
            s.setX(0);
            s.setY(100);
            s.show();
            g.refresh();
            grid = g;
            stage = s;
        });
        FxWait.settled();
        person = new Person();
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (person != null) person.close();
        } finally {
            FxWait.onFx(() -> { if (stage != null) stage.close(); });
        }
    }

    private Person p() { return Present.of(person); }

    private List<Node> content() throws InterruptedException {
        return FxWait.fx(() -> List.copyOf(((VBox) Present.of(grid).getContent()).getChildren()));
    }

    private @Nullable Button set(String title) throws InterruptedException {
        return (Button) content().stream().filter(n -> n instanceof Button b && title.equals(b.getText())).findFirst().orElse(null);
    }

    private int stickersOf(String title) throws InterruptedException {
        List<Node> c = content();
        int i = c.indexOf(set(title));
        return i >= 0 && i + 1 < c.size() && c.get(i + 1) instanceof FlowPane f ? FxWait.fx(() -> f.getChildren().size()) : 0;
    }

    @Test
    @Covers("emoji/StickerSetSection.java:nodes.head")
    void aSetsHeaderPressedOpensItAndPressedAgainClosesIt() throws Exception {
        FxWait.until("your set listed", () -> set("Gatitos") != null);
        Button head = Present.of(set("Gatitos"));
        Person.reachable(head);
        p().press(head);
        FxWait.until("its stickers", () -> stickersOf("Gatitos") == 2);
        p().press(Present.of(set("Gatitos")));
        FxWait.until("closed again", () -> stickersOf("Gatitos") == 0);
    }

    @Test
    @Covers("emoji/StickerGrid.java:refresh.library.rebuildFavorites")
    void theButtonBesideFavouritesRebuildsThem() throws Exception {
        String name = app.unichat.support.I18n.t("library.rebuildFavorites");
        FxWait.until("the button beside Favoritos", () -> Present.of(grid).lookupAll(".button").stream().anyMatch(n -> name.equals(n.getAccessibleText())));
        Node rebuild = FxWait.fx(() -> Present.of(grid).lookupAll(".button").stream().filter(n -> name.equals(n.getAccessibleText())).findFirst().orElseThrow());
        Person.reachable(rebuild);
        p().press(rebuild);
        FxWait.until("the core says how it went", () -> toasts.size() == 2);
        assertEquals(List.of("Actualizando tus favoritos desde sus sets…", "1 favorito actualizado"), toasts, "what it does, then how it went");
        assertEquals(List.of(fresh.url()), Present.of(library).favorites(MediaLibrary.Kind.STICKER).stream().map(MediaLibrary.Item::url).toList());
    }
}

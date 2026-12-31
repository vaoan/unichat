package app.unichat.ui.emoji;

import app.unichat.Present;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The emoji list and an emoji's button, pressed and moved through as a person does (the pointer, the arrows, Enter), and
 * an emoji's library menu opened with the other button: it stays while the pointer goes to it, and does what it says.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EmojiPressUiTest {
    @TempDir Path dir;
    private final List<String> picked = new CopyOnWriteArrayList<>();
    private @Nullable PersonStage shown;
    private @Nullable MediaLibrary library;
    private @Nullable Picks picks;

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        MediaLibrary lib = new MediaLibrary(dir.resolve("media-library.json"));
        library = lib;
        picks = TestPicks.of(new MockChatService(), lib);
    }

    private <T extends Parent> T shown(T root, double width, double height) throws InterruptedException {
        shown = PersonStage.show(root, width, height);
        return root;
    }

    @AfterEach
    void close() throws Exception {
        if (shown != null) shown.close();
    }

    private Person p() { return Present.of(shown).person; }

    private EmojiGrid grid() throws InterruptedException {
        EmojiGrid g = shown(FxWait.fx(() -> new EmojiGrid(Present.of(picks), Picks.EmojiMode.PLAIN, picked::add, t -> { })), 340, 500);
        ListView<?> list = FxWait.fx(() -> (ListView<?>) g.lookupAll(".emoji-list").stream().filter(n -> n instanceof ListView).findFirst().orElseThrow());
        FxWait.until("the emoji are drawn", () -> !list.getItems().isEmpty() && first(g) != null);
        FxWait.settled();
        return g;
    }

    /** The first emoji button shown. */
    private static @Nullable Button first(EmojiGrid g) {
        for (Node n : g.lookupAll(".emoji-button")) {
            if (n instanceof Button b && b.isVisible() && b.getProperties().get("emoji") instanceof String && b.getScene() != null) return b;
        }
        return null;
    }

    private static String emojiOf(Node n) {
        return String.valueOf(n.getProperties().get("emoji"));
    }

    private static Node focused(EmojiGrid g) {
        return Present.of(g.getScene().getFocusOwner());
    }

    @Test
    @Covers("emoji/EmojiGrid.java:updateItem.button")
    void anEmojiPressedIsPicked() throws Exception {
        EmojiGrid g = grid();
        Button b = Present.of(FxWait.fx(() -> first(g)));
        Person.accessible(b);
        String e = FxWait.fx(() -> emojiOf(b));
        p().press(b);
        assertEquals(List.of(e), picked);
    }

    /** Down from the search goes to the emoji, the arrows move between them, and Enter (or Space) picks the one there. */
    @Test
    @Covers({"key:TO_LIST", "key:MOVE_RIGHT", "key:MOVE_LEFT", "key:MOVE_DOWN", "key:MOVE_UP", "key:CHOOSE"})
    void theArrowsMoveThroughTheEmojiAndEnterPicks() throws Exception {
        EmojiGrid g = grid();
        p().press(g.searchField());
        p().keys(KeyCode.DOWN);
        assertTrue(FxWait.fx(() -> focused(g) instanceof Button), "↓ goes to the emoji: " + FxWait.fx(() -> focused(g)));
        String start = FxWait.fx(() -> emojiOf(focused(g)));
        p().keys(KeyCode.RIGHT);
        String right = FxWait.fx(() -> emojiOf(focused(g)));
        assertNotEquals(start, right, "→ the next one");
        p().keys(KeyCode.LEFT);
        assertEquals(start, FxWait.fx(() -> emojiOf(focused(g))), "← back");
        p().keys(KeyCode.DOWN);
        String below = FxWait.fx(() -> emojiOf(focused(g)));
        assertNotEquals(start, below, "↓ a row down");
        p().keys(KeyCode.UP);
        assertEquals(start, FxWait.fx(() -> emojiOf(focused(g))), "↑ back up");
        p().keys(KeyCode.ENTER);
        assertEquals(List.of(start), picked, "Enter picks the one there");
        p().keys(KeyCode.RIGHT);
        p().keys(KeyCode.SPACE);
        assertEquals(List.of(start, right), picked, "and Space");
    }

    /** Enter or Space held on an emoji picks it once: the key's repeated presses while it's down pick nothing more. */
    @Test
    @Covers("key:CHOOSE")
    void aChooseKeyHeldDownPicksOnce() throws Exception {
        EmojiGrid g = grid();
        p().press(g.searchField());
        p().keys(KeyCode.DOWN);
        String first = FxWait.fx(() -> emojiOf(focused(g)));
        p().hold(KeyCode.ENTER, 3);
        assertEquals(List.of(first), picked, "Enter held: once");
        p().hold(KeyCode.SPACE, 3);
        assertEquals(List.of(first, first), picked, "Space held: once, again after it was let go");
    }

    /**
     * Enter held on one emoji and let go on another (the focus moved meanwhile): the next Enter there picks. Let go
     * elsewhere, the first never hears its release.
     */
    @Test
    @Covers("key:CHOOSE")
    void aChooseKeyLetGoElsewherePicksAgainOnItsNextPress() throws Exception {
        EmojiGrid g = grid();
        p().press(g.searchField());
        p().keys(KeyCode.DOWN);
        String first = FxWait.fx(() -> emojiOf(focused(g)));
        p().down(KeyCode.ENTER);
        p().keys(KeyCode.RIGHT); // the focus moves on while Enter is down
        p().up(KeyCode.ENTER);
        assertEquals(List.of(first), picked, "picked once, at its press");
        p().keys(KeyCode.LEFT);
        p().keys(KeyCode.ENTER);
        assertEquals(List.of(first, first), picked, "back on it, Enter picks again");
    }

    /** Typed in the search, Enter takes the first found. */
    @Test
    @Covers("key:CHOOSE")
    void enterInTheSearchTakesTheFirstFound() throws Exception {
        EmojiGrid g = grid();
        Person.reachable(g.searchField());
        p().press(g.searchField());
        p().type("cara derrit");
        p().keys(KeyCode.ENTER);
        assertEquals(List.of("🫠"), picked);
    }

    /** A favourite emoji's tile, as the Favourites tab draws it: pressed it's picked, and its menu stays and does what it says. */
    @Test
    @Covers({"emoji/FavoritesPane.java:tile.button", "emoji/LibraryMenu.java:attach.tile.setOnContextMenuRequested", "emoji/LibraryMenu.java:menu.item"})
    void aFavouriteEmojisTilePicksItAndItsMenuStaysAndDoesWhatItSays() throws Exception {
        Picks k = Present.of(picks);
        MediaLibrary.Item item = MediaLibrary.emoji("😀");
        Present.of(library).toggleFavorite(item);
        MockChatService svc = new MockChatService();
        FavoritesPane pane = shown(FxWait.fx(() -> {
            FavoritesPane f = new FavoritesPane(k, new StickerGrid(svc, k, () -> null, t -> { }), new GifGrid(svc, k, () -> null, t -> { }),
                    picked::add, t -> { });
            f.refresh();
            return f;
        }), 400, 400);
        FxWait.until("the favourite drawn", () -> tileOf(pane, "😀") != null);
        Button b = Present.of(FxWait.fx(() -> tileOf(pane, "😀")));
        Person.reachable(b);
        p().press(b);
        assertEquals(List.of("😀"), picked);

        // Its menu is the window's root's (its styles), opened over the emoji.
        p().opensByRightPress(b, pane).staysWhilePointerLeaves().dismiss();
        Picks.ItemChoice unfavourite = k.menu(item, null).stream().filter(c -> c.act() == Picks.Act.FAVORITE).findFirst().orElseThrow();
        Person.Opened menu = p().opensByRightPress(b, pane).staysWhilePointerLeaves();
        menu.choose(unfavourite.label());
        menu.closed();
        FxWait.until("no longer a favourite", () -> !Present.of(library).isFavorite(item));
    }

    private static @Nullable Button tileOf(javafx.scene.Parent pane, String emoji) {
        return pane.lookupAll(".emoji-button").stream().filter(n -> n instanceof Button b && emoji.equals(b.getText()) && b.isVisible())
                .map(Button.class::cast).findFirst().orElse(null);
    }
}

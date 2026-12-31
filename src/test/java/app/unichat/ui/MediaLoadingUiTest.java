package app.unichat.ui;

import app.unichat.TestPictures;
import app.unichat.model.MessageType;
import app.unichat.service.ScriptedChatService;
import app.unichat.settings.Settings;
import app.unichat.ui.chats.SidePanel;
import java.io.IOException;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import app.unichat.Present;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static app.unichat.ui.TimelineWindow.CHAT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A sticker or picture shows its download as it really goes (a ring with the share that arrived), and one that couldn't
 * be downloaded offers to try again, in the chat and in the panel's sticker sets.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MediaLoadingUiTest {
    @SuppressWarnings("NullAway.Init") // each test sets it before use
    private TimelineWindow w;

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private String sticker() throws IOException {
        Files.createDirectories(Settings.dataDir());
        Path p = Files.createTempFile(Settings.dataDir(), "sticker", ".png");
        return TestPictures.still(p, "png", 256, 256).toUri().toString();
    }

    private Node ring(Node in) {
        return in.lookup(".media-loading");
    }

    private Button retry(Node in) {
        return (Button) in.lookup(".media-retry");
    }

    /** The newest message's bubble; it fails (a wait goes on) while there's none drawn. */
    private Node newestBubble() {
        javafx.scene.control.IndexedCell<?> last = w.flow().getLastVisibleCell();
        return Present.of(last == null ? null : last.getGraphic());
    }

    /** {@code -Dunichat.loadingShot=<prefix>} saves what {@code n} looks like (a load is too short for a snapshot run). */
    private static void shot(Node n, String name) throws IOException, InterruptedException {
        String prefix = System.getProperty("unichat.loadingShot");
        if (prefix == null) return;
        var img = FxWait.fx(() -> n.snapshot(null, null));
        javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(img, null), "png", Path.of(prefix + name + ".png").toFile());
    }

    private long retries() {
        return w.scene.getRoot().lookupAll(".sticker-tile").stream().filter(t -> retry(t) != null).count();
    }

    /** What the sticker tab shows, for a failure to say: its sections' titles and how its tiles are. */
    private String tilesSeen() {
        var tiles = w.scene.getRoot().lookupAll(".sticker-tile");
        Node grid = w.scene.getRoot().lookup(".sticker-grid");
        List<String> titles = grid == null ? List.of() : grid.lookupAll(".label").stream()
                .map(n -> ((javafx.scene.control.Labeled) n).getText()).filter(t -> t != null && !t.isBlank()).toList();
        return tiles.size() + " tiles, " + tiles.stream().filter(t -> retry(t) != null).count() + " to try again, "
                + tiles.stream().filter(t -> ring(t) != null).count() + " loading, " + tiles.stream().filter(this::drawn).count()
                + " drawn; titles " + titles;
    }

    private boolean drawn(Node in) {
        return in.lookupAll("ImageView").stream().anyMatch(n -> n instanceof ImageView v && v.getImage() != null);
    }

    @Test
    void aStickerShowsHowMuchArrivedThenItsPicture() throws Exception {
        w = TimelineWindow.open(5);
        String url = sticker();
        ScriptedChatService.Gate downloads = w.svc.holdDownloads();
        w.svc.receive(CHAT, m -> {
            m.setType(MessageType.STICKER);
            m.setMediaUrl(url);
            m.setMimeType("image/png");
            m.setSize(256, 256);
            m.setBody("sticker");
        });
        FxWait.until("its ring shows", () -> w.showsNewest() && ring(newestBubble()) != null);
        assertEquals("Cargando…", FxWait.fx(() -> ring(newestBubble()).getAccessibleText()), "nothing known yet: it goes round");
        downloads.report(0.5);
        FxWait.until("half the download is 40 % of the way, its frames still to be read (and a screen reader hears it)",
                () -> "Cargando, 40 %".equals(ring(newestBubble()).getAccessibleText()));
        shot(FxWait.fx(this::newestBubble), "ring");
        downloads.release();
        FxWait.until("the picture, and no ring", () -> drawn(newestBubble()) && ring(newestBubble()) == null);
    }

    @Test
    void aStickerThatCouldntBeDownloadedOffersToTryAgain() throws Exception {
        w = TimelineWindow.open(5);
        String url = sticker();
        ScriptedChatService.Gate downloads = w.svc.holdDownloads();
        w.svc.receive(CHAT, m -> {
            m.setType(MessageType.STICKER);
            m.setMediaUrl(url);
            m.setMimeType("image/png");
            m.setSize(256, 256);
            m.setBody("sticker");
        });
        FxWait.until("its ring shows", () -> w.showsNewest() && ring(newestBubble()) != null);
        downloads.fail();
        FxWait.until("a way to try again", () -> retry(newestBubble()) != null && ring(newestBubble()) == null);
        shot(FxWait.fx(this::newestBubble), "retry");
        int windows = FxWait.fx(() -> Window.getWindows().size());
        FxWait.onFx(() -> {
            retry(newestBubble()).fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                    0, 0, 0, 0, javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true,
                    false, true, null));
        });
        FxWait.settled();
        assertEquals(windows, FxWait.fx(() -> Window.getWindows().size()), "a click on it opens nothing else (the viewer)");

        ScriptedChatService.Gate again = w.svc.holdDownloads();
        FxWait.onFx(() -> retry(newestBubble()).fire());
        FxWait.until("loading again", () -> ring(newestBubble()) != null && retry(newestBubble()) == null);
        again.release();
        FxWait.until("the picture this time", () -> drawn(newestBubble()) && ring(newestBubble()) == null);
    }

    // Twice: the second time the first's sticker is decoded and kept, as one another test drew in the same run would be.
    @org.junit.jupiter.api.RepeatedTest(2)
    void aStickerSetsTilesShowTheirLoadAndCanTryAgain() throws Exception {
        // The run's media library, read again from nothing: favourites another test left drew a tab of other tiles.
        Files.deleteIfExists(Settings.dataDir().resolve("media-library.json"));
        app.unichat.service.picks.Libraries.forget();
        // And no picture decoded before: a demo sticker another test drew is kept (Stills) and its tile is drawn at
        // once, with no download to fail, so only five offered to try again (CI, 2026-12-31).
        app.unichat.ui.media.Pictures.forget();
        w = TimelineWindow.open(5);
        ScriptedChatService.Gate downloads = w.svc.holdDownloads();
        FxWait.onFx(() -> w.view.showPanel(SidePanel.Tab.STICKERS));
        FxWait.until("the demo's set is listed", () -> w.scene.getRoot().lookup(".sticker-set") != null);
        FxWait.onFx(() -> ((Button) w.scene.getRoot().lookup(".sticker-set")).fire());
        FxWait.until("its tiles load", () -> w.scene.getRoot().lookupAll(".sticker-tile").stream().anyMatch(t -> ring(t) != null));
        downloads.fail();
        // Until each tile is done loading, then how many offer to try again: a wrong count is said now, with what was
        // seen, not at JUnit's limit.
        FxWait.until("each tile done loading", () -> {
            var tiles = w.scene.getRoot().lookupAll(".sticker-tile");
            return retries() >= 6 || (!tiles.isEmpty() && tiles.stream().noneMatch(t -> ring(t) != null));
        });
        String seen = FxWait.fx(this::tilesSeen);
        assertTrue(FxWait.fx(this::retries) >= 6, "each tile offers to try again: " + seen);
        shot(FxWait.fx(() -> w.scene.getRoot().lookup(".sticker-set").getParent()), "set");
        ScriptedChatService.Gate again = w.svc.holdDownloads();
        Node tile = FxWait.fx(() -> w.scene.getRoot().lookupAll(".sticker-tile").stream().filter(t -> retry(t) != null).findFirst().orElseThrow());
        FxWait.onFx(() -> retry(tile).fire());
        again.release();
        FxWait.until("that tile's sticker shows", () -> drawn(tile) && retry(tile) == null && ring(tile) == null);
    }
}

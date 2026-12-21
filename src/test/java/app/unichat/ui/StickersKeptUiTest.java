package app.unichat.ui;

import app.unichat.TestPictures;
import app.unichat.model.MessageType;
import app.unichat.settings.Settings;
import app.unichat.ui.chats.SidePanel;
import app.unichat.ui.media.AnimatedImage;
import app.unichat.ui.media.Pictures;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Objects;

import static app.unichat.ui.TimelineWindow.CHAT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The chat's stickers stay as they are when the side panel opens or closes: the chat's width changes, its rows are built
 * again, and each sticker read its frames again from its file, as the panel's own stickers had filled the decoded cache.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StickersKeptUiTest {
    private static List<ImageView> stickers(TimelineWindow w) {
        return w.flow().lookupAll(".sticker-box").stream().map(b -> (ImageView) b.lookup(".image-view")).filter(Objects::nonNull).toList();
    }

    @Test
    void openingAndClosingTheSidePanelReadsNoStickerAgain() throws Exception {
        TimelineWindow w = TimelineWindow.open(5);
        try {
            check(w);
        } finally {
            w.close();
        }
    }

    /** The same with the window on the wire: a sticker's file comes later, and what still plays is used, not read again. */
    @Test
    void aStickersFileThatComesLaterIsNotReadAgain() throws Exception {
        app.unichat.OverTheWire.on();
        TimelineWindow w = TimelineWindow.open(5);
        try {
            check(w);
        } finally {
            w.close();
        }
    }

    private static void check(TimelineWindow w) throws IOException, InterruptedException {
        Files.createDirectories(Settings.dataDir());
        for (int i = 0; i < 3; i++) {
            String url = TestPictures.gif(Files.createTempFile(Settings.dataDir(), "sticker", ".gif"), 128, 128, 8).toUri().toString();
            w.svc.receive(CHAT, m -> {
                m.setType(MessageType.STICKER);
                m.setMediaUrl(url);
                m.setMimeType("image/gif");
                m.setSize(96, 96); // small: all three in sight, as what isn't lets its frames go
                m.setBody("sticker");
            });
        }
        FxWait.until("the three stickers drawn", () -> stickers(w).size() == 3 && stickers(w).stream().allMatch(v -> v.getImage() != null));
        FxWait.settled();
        assertTrue(FxWait.fx(() -> stickers(w).stream().allMatch(AnimatedImage::onScreen)), "all in sight");
        Pictures.forget(); // what the panel's own stickers do to the decoded cache
        int read = AnimatedImage.framesRead();
        for (SidePanel.Tab t : new SidePanel.Tab[] {SidePanel.Tab.STICKERS, SidePanel.Tab.STICKERS}) {
            List<ImageView> before = FxWait.fx(() -> stickers(w));
            FxWait.onFx(() -> w.view.togglePanel(t)); // open, then close
            List<Image> shownAtOnce = FxWait.fx(() -> stickers(w).stream().map(ImageView::getImage).toList());
            assertTrue(shownAtOnce.stream().allMatch(Objects::nonNull), "never blank, not for a frame");
            FxWait.settled();
            assertTrue(FxWait.fx(() -> w.flow().lookupAll(".media-loading").isEmpty()), "no ring: nothing loads");
            assertTrue(FxWait.fx(() -> !before.equals(stickers(w))), "the rows were built again");
        }
        assertEquals(read, AnimatedImage.framesRead(), "no sticker's frames were read again");
    }
}

package app.unichat.ui.media;

import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The photos kept for a row built again hold a few chats' worth of pictures, never more: 300 of them by soft reference
 * kept every photo of the last few hundred (a 640x420 one decoded at twice its size is ~1 MB, and its texture as much
 * again), and G1 never cleared them with a 1 GB heap (measured headless over 300 chats: 110 MB of photos after a minute).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class StillsUiTest {
    private static final int W = 640;
    private static final int H = 420;
    private static final long ONE = (long) W * H * 4;
    /** What the photos of a few chats take: the budget the test holds the cache to. */
    private static final long BUDGET = Stills.BYTES;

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

    @AfterEach
    void empty() {
        Stills.forget();
    }

    @Test
    void manyPhotosSeenKeepOnlyTheBudgetsWorth() {
        int photos = 150;
        for (int i = 0; i < photos; i++) Stills.put("mxc://s/photo-" + i, W, H, new WritableImage(W, H));
        int kept = 0;
        for (int i = 0; i < photos; i++) if (Stills.get("mxc://s/photo-" + i, W, H) != null) kept++;
        assertTrue(kept * ONE <= BUDGET, kept + " photos kept, " + ((kept * ONE) >> 20) + " MB");
        assertTrue(kept >= 20, "a few chats' worth stays: " + kept);
        assertNotNull(Stills.get("mxc://s/photo-" + (photos - 1), W, H), "the last one seen is there");
    }

    @Test
    void aPhotoLookedAtAgainStaysWhileOlderOnesGo() {
        Image first = new WritableImage(W, H);
        Stills.put("mxc://s/first", W, H, first);
        for (int i = 0; i < 200; i++) {
            Stills.put("mxc://s/other-" + i, W, H, new WritableImage(W, H));
            assertSame(first, Stills.get("mxc://s/first", W, H), "looked at each time: never the one to go");
        }
    }
}

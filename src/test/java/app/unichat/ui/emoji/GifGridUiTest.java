package app.unichat.ui.emoji;

import app.unichat.api.Core;
import app.unichat.api.GifProviderInfo;
import app.unichat.api.GifSearching;
import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The GIF grid searches only through the core's {@link GifSearching}: none on, it says how; on, it shows what came. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class GifGridUiTest {
    @TempDir
    Path dir;

    /** One provider on, whose trending is two GIFs. */
    private static final class Fake implements GifSearching {
        @Override public List<GifProviderInfo> providers() { return List.of(new GifProviderInfo("giphy", "Giphy", "https://example.invalid/key")); }
        @Override public int active() { return 1; }
        @Override public List<Gif> search(String query, int limit) { return List.of(); }
        @Override public List<Gif> trending(int limit) {
            return List.of(new Gif("giphy", "1", "a cat", "https://example.invalid/1.gif", null, "https://example.invalid/1.gif", 100, 100),
                    new Gif("giphy", "2", "a dog", "https://example.invalid/2.gif", null, "https://example.invalid/2.gif", 100, 100));
        }
        @Override public Path download(String url, String ext) { throw new UnsupportedOperationException("not sent here"); }
    }

    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    private GifGrid open() throws InterruptedException {
        MediaLibrary library = new MediaLibrary(dir.resolve("library.json"));
        return FxWait.fx(() -> {
            GifGrid g = new GifGrid(new MockChatService(), library, () -> null, () -> null, t -> { });
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(g, 500, 600));
            s.show();
            g.refresh();
            return g;
        });
    }

    private static boolean says(GifGrid g, String text) {
        return g.lookupAll(".label").stream().anyMatch(n -> text.equals(((Label) n).getText()));
    }

    @Test
    void withNoProviderOnItSaysHowToTurnOneOn() throws InterruptedException {
        Core.use(GifSearching.NONE);
        GifGrid g = open();
        assertTrue(FxWait.fx(() -> says(g, I18n.t("gif.needProvider"))));
        FxWait.onFx(() -> g.getScene().getWindow().hide());
    }

    @Test
    void withOneOnItShowsWhatTheCoreFound() throws InterruptedException {
        Core.use(new Fake());
        GifGrid g = open();
        FxWait.until("two GIF tiles", () -> g.lookupAll(".gif-tile").size() == 2);
        assertTrue(FxWait.fx(() -> !says(g, I18n.t("gif.needProvider"))));
        FxWait.onFx(() -> g.getScene().getWindow().hide());
    }
}

package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A sticker's or GIF's menu in the panel: its favourite is the core's to keep and to say (review: the window said "removed"). */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LibraryMenuUiTest {
    @Test
    void aFavouriteFromItsMenuIsKeptAndSaidByTheCore(@TempDir Path dir) throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        List<String> toasts = new CopyOnWriteArrayList<>();
        MockChatService svc = new MockChatService();
        try {
            Picks picks = TestPicks.of(svc, new MediaLibrary(dir.resolve("lib.json")), toasts::add);
            MediaLibrary.Item item = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/s", "image/png", 8, 8, null);
            FxWait.onFx(() -> LibraryMenu.menu(picks, item, null).getItems().stream()
                    .filter(i -> I18n.t("message.addFavorite").equals(i.getText())).findFirst().orElseThrow().fire());
            assertTrue(picks.isFavorite(item));
            assertEquals(List.of(I18n.t("library.added", I18n.t("library.kind.sticker"))), toasts, "the core's word, once");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }
}

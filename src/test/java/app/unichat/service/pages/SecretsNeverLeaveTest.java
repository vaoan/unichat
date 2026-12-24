package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.GifSearching;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.service.FakeGifs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** What a window is sent of a page, as the wire writes it, never holds a secret the person saved. */
class SecretsNeverLeaveTest {
    private static final String GIF_KEY = "gif-secret-123";
    private static final String TELEGRAM_HASH = "0123456789abcdef0123456789abcdef";
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final GifSearching gifsBefore = Core.gifs();
    private final app.unichat.api.TelegramApiKeys keysBefore = Core.telegramKeys();

    @BeforeEach
    void saved() {
        Core.use(new MemoryPreferences(dir));
        Core.use(new FakeGifs());
        Core.preferences().set("gif.klipy.key", GIF_KEY);
        Core.preferences().setBool("server.local", true);
        app.unichat.service.FakeTelegramKeys keys = new app.unichat.service.FakeTelegramKeys();
        keys.save("123", TELEGRAM_HASH);
        Core.use(keys);
    }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(gifsBefore);
        Core.use(keysBefore);
    }

    @Test
    void noPageCarriesASavedSecret() throws Exception {
        Book book = Book.standard();
        for (PageMaker m : book.listed()) {
            String sent = app.unichat.wire.WireJson.mapper().writeValueAsString(m.draw(Contexts.plain()).page());
            assertFalse(sent.contains(GIF_KEY), m.id() + " sends a saved GIF key");
            assertFalse(sent.contains(TELEGRAM_HASH), m.id() + " sends Telegram's saved hash");
        }
    }

    /** The cloud page: the WebDAV password typed, and the person's own app key, saved or typed, are never sent back. */
    @Test
    void theCloudPageCarriesNoPasswordNorAppKey() throws Exception {
        app.unichat.api.CloudAccounts accountsBefore = Core.cloudAccounts();
        Core.use(new app.unichat.service.FakeCloudAccounts());
        try {
            CloudPage page = new CloudPage();
            Context c = Contexts.of(new app.unichat.service.MockChatService(),
                    new app.unichat.service.FakeSession(new app.unichat.service.FakeCloud()), () -> { });
            Core.preferences().set("cloud.dropboxAppKey", "saved-app-key-42");
            page.draw(c).set("cloud.service", "DROPBOX");
            page.draw(c).set("cloud.appKey", "typed-app-key-43");
            String dropbox = app.unichat.wire.WireJson.mapper().writeValueAsString(page.draw(c).page());
            assertFalse(dropbox.contains("saved-app-key-42"), "the app key saved");
            assertFalse(dropbox.contains("typed-app-key-43"), "the app key typed");
            page.draw(c).set("cloud.service", "OTHER");
            page.draw(c).set("cloud.secret", "dav-password-44");
            String webdav = app.unichat.wire.WireJson.mapper().writeValueAsString(page.draw(c).page());
            assertFalse(webdav.contains("dav-password-44"), "the WebDAV password typed");
        } finally {
            Core.use(accountsBefore);
        }
    }
}

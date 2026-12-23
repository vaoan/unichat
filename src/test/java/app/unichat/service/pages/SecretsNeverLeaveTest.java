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
}

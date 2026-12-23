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
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final GifSearching gifsBefore = Core.gifs();

    @BeforeEach
    void saved() {
        Core.use(new MemoryPreferences(dir));
        Core.use(new FakeGifs());
        Core.preferences().set("gif.klipy.key", GIF_KEY);
    }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(gifsBefore);
    }

    @Test
    void noPageCarriesASavedSecret() throws Exception {
        Book book = Book.standard();
        for (PageMaker m : book.listed()) {
            String sent = app.unichat.wire.WireJson.mapper().writeValueAsString(m.draw(Contexts.plain()).page());
            assertFalse(sent.contains(GIF_KEY), m.id() + " sends a saved secret");
        }
    }
}

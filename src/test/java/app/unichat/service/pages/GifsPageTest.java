package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.GifSearching;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.service.FakeGifs;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → GIF, as the core draws it for any window. */
class GifsPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final GifSearching gifsBefore = Core.gifs();

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(new FakeGifs());
    }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(gifsBefore);
    }

    @Test
    void eachProviderIsOnOffWithItsKeyAndPage() {
        Drawn d = new GifsPage().draw(Contexts.plain());
        assertEquals(Kind.TOGGLE, d.item("gifs.klipy.on").kind());
        assertEquals("false", d.item("gifs.klipy.on").value());
        assertEquals(Kind.SECRET, d.item("gifs.klipy.key").kind());
        assertEquals(I18n.t("settings.gifs.keyOf", "Klipy"), d.item("gifs.klipy.key").a11y());
        assertEquals(FakeGifs.KLIPY.keyUrl(), d.item("gifs.klipy.getKey").detail());
        assertFalse(d.has("gifs.klipy.removeKey"), "no key saved, none to remove");
        d.set("gifs.klipy.on", "true");
        assertEquals("true", Core.preferences().getString("gif.klipy.enabled", "false"));
    }

    @Test
    void aKeyTypedIsSavedAndRemoved() throws Exception {
        new GifsPage().draw(Contexts.plain()).set("gifs.klipy.key", "  abc123  ");
        assertEquals("abc123", Core.preferences().getString("gif.klipy.key", ""));
        Drawn saved = new GifsPage().draw(Contexts.plain());
        assertEquals(app.unichat.api.SettingsPages.HELD, saved.item("gifs.klipy.key").value(), "a saved key never goes to a window, only that it is held");
        assertEquals(I18n.t("settings.gifs.keySaved"), saved.item("gifs.klipy.key").help());
        assertTrue(saved.has("gifs.klipy.removeKey"));
        saved.press("gifs.klipy.removeKey", "").get();
        assertEquals("", Core.preferences().getString("gif.klipy.key", ""));
        assertFalse(new GifsPage().draw(Contexts.plain()).has("gifs.klipy.removeKey"));
    }
}

package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How the keys of this computer are written: ⌘ on a Mac, Ctrl elsewhere. */
class KeyNamesTest {
    @Test
    void onlyAMacHasACommandKey() {
        assertEquals(Os.mac() ? "⌘K" : "Ctrl+K", KeyNames.key("K"));
        assertEquals(Os.mac() ? "⌘Shift+U" : "Ctrl+Shift+U", KeyNames.key("Shift+U"));
    }

    @Test
    void theZoomKeysAreNamedAsThisComputerNamesThem() {
        String k = Os.mac() ? "⌘" : "Ctrl+";
        assertEquals(k + "+ / " + k + "− / " + k + "0", KeyNames.zoomKeys());
    }
}

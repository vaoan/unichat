package app.unichat.ui;

import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A JavaFX key named as the core names keys ({@code docs/PROTOCOL.md}), on a Mac and elsewhere. */
class ShortcutsTest {
    private static String mac(KeyCode c, String text, boolean cmd, boolean ctrl, boolean alt, boolean shift) {
        return Shortcuts.name(c, text, cmd, ctrl, cmd, alt, shift, true);
    }

    private static String pc(KeyCode c, String text, boolean ctrl, boolean win, boolean alt, boolean shift) {
        return Shortcuts.name(c, text, ctrl, ctrl, win, alt, shift, false);
    }

    @Test
    void aKeyEventIsNamedAsTheCoreNamesIt() {
        assertEquals("Shortcut+K", mac(KeyCode.K, "k", true, false, false, false));
        assertEquals("Shortcut+K", pc(KeyCode.K, "k", true, false, false, false), "Ctrl is the PC's shortcut, said once");
        assertEquals("Shortcut+Shift+U", mac(KeyCode.U, "U", true, false, false, true));
        assertEquals("Ctrl+Alt+U", mac(KeyCode.U, "", false, true, true, false), "a Mac's Ctrl is a key of its own");
        assertEquals("Meta+A", pc(KeyCode.A, "a", false, true, false, false), "the Windows key");
        assertEquals("Alt+Up", mac(KeyCode.UP, "", false, false, true, false));
        assertEquals("Shift+F6", pc(KeyCode.F6, "", false, false, false, true));
        assertEquals("Esc", mac(KeyCode.ESCAPE, "", false, false, false, false));
        assertEquals("Menu", pc(KeyCode.CONTEXT_MENU, "", false, false, false, false));
        assertEquals("Shortcut++", mac(KeyCode.ADD, "+", true, false, false, false));
        assertEquals("Shortcut+=", mac(KeyCode.EQUALS, "=", true, false, false, false));
        assertEquals("Shortcut+-", pc(KeyCode.SUBTRACT, "-", true, false, false, false));
        assertEquals("Shortcut+0", mac(KeyCode.NUMPAD0, "0", true, false, false, false), "a numpad digit is the digit");
        assertEquals("Shortcut+1", mac(KeyCode.DIGIT1, "1", true, false, false, false));
        assertEquals("Shortcut+,", mac(KeyCode.COMMA, ",", true, false, false, false));
        assertEquals("Shortcut+`", mac(KeyCode.BACK_QUOTE, "`", true, false, false, false));
        assertEquals("Shortcut+º", mac(KeyCode.UNDEFINED, "º", true, false, false, false), "a key with no name of its own: what it types");
        assertEquals("Shift+!", pc(KeyCode.UNDEFINED, "!", false, false, false, true));
        assertEquals("Alt+A", mac(KeyCode.A, "å", false, false, true, false), "a letter is its key, whatever it types");
        assertEquals("R", mac(KeyCode.R, "r", false, false, false, false));
        assertEquals("Shift+1", pc(KeyCode.DIGIT1, "!", false, false, false, true));
        assertEquals("Shortcut+L", Shortcuts.name(KeyCode.L, "", true, true, true, false, false, true), "⌘ and Ctrl both held, on a Mac: the shortcut's");
        assertEquals("Shortcut+L", Shortcuts.name(KeyCode.L, "", true, true, true, false, false, false), "and elsewhere");
        assertEquals("Caps Lock", mac(KeyCode.CAPS, "", false, false, false, false), "nothing typed: the key's own name");
    }

    @Test
    void whatTypesACharacterIsSaid() {
        org.junit.jupiter.api.Assertions.assertTrue(Shortcuts.types("ñ"));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types(" "));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types(""));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types("\r"));
    }
}

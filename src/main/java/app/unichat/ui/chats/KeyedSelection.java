package app.unichat.ui.chats;

import javafx.scene.control.ListView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;

/**
 * Whether a list's selection last moved by the keyboard (an arrow onto a row) or by a press: a chat arrowed onto leaves
 * the keyboard in the list, one pressed takes it to its message box.
 */
final class KeyedSelection {
    private boolean byKeys;

    private KeyedSelection() {}

    /** Follows {@code list}'s keys and presses from now on. */
    static KeyedSelection of(ListView<?> list) {
        KeyedSelection k = new KeyedSelection();
        list.addEventFilter(KeyEvent.KEY_PRESSED, e -> k.byKeys = true);
        list.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> k.byKeys = false);
        return k;
    }

    /** Whether the last key or press on the list was a key. */
    boolean byKeys() { return byKeys; }

    /**
     * Whether {@code list} has the keyboard on a row (a first one to start from, one arrowed onto): a redraw of the core
     * keeps that row, though it isn't the open chat.
     */
    static boolean held(ListView<?> list) {
        return list.isFocused() && !list.getSelectionModel().isEmpty();
    }
}

package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.jspecify.annotations.Nullable;

/** A key pressed in the message box, read as the core's keys name it ({@link MessageBox.Key}). Drawing only: the core says what each does. */
final class ComposerKeys {
    static final String SEND = "send";
    static final String NEWLINE = "newline";
    static final String EDIT_LAST = "editLastWhenEmpty";

    private ComposerKeys() {}

    /** What {@code e} does in {@code view}'s box, or null when the core gives it no meaning (the box's own). */
    static @Nullable String action(MessageBox.BoxView view, KeyEvent e) {
        String combo = combo(e);
        for (MessageBox.Key k : view.keys()) if (k.combo().equals(combo)) return k.action();
        return null;
    }

    /** {@code e} as the core writes a combo: {@code Shortcut+}, {@code Shift+}, {@code Alt+}, then the key. */
    static String combo(KeyEvent e) {
        StringBuilder b = new StringBuilder();
        if (e.isShortcutDown()) b.append("Shortcut+");
        if (e.isShiftDown()) b.append("Shift+");
        if (e.isAltDown()) b.append("Alt+");
        return b.append(name(e.getCode())).toString();
    }

    private static String name(KeyCode code) {
        return code == KeyCode.ENTER ? "Enter" : code == KeyCode.UP ? "Up" : code.getName();
    }

    /** {@code view} once its message went: no mode, as the core will say when it has it. */
    static MessageBox.BoxView sent(MessageBox.BoxView view) {
        return new MessageBox.BoxView(view.chatId(), MessageBox.Mode.NONE, "", "", view.placeholder(), view.a11y(), view.help(),
                view.micWhenEmpty(), view.keys(), view.attach(), view.formats(), view.recording(), view.statuses());
    }
}

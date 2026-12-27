package app.unichat.service.compose;

import app.unichat.api.MessageBox;

import java.util.ArrayList;
import java.util.List;

/** What each key does in a message box: Enter sends or breaks the line as the person chose, and the other with a modifier. Pure. */
final class BoxKeys {
    static final String SEND = "send";
    static final String NEWLINE = "newline";
    static final String EDIT_LAST = "editLastWhenEmpty";

    private BoxKeys() {}

    /**
     * {@code sendOnEnter}: Enter sends (Shift or Alt breaks the line, ⌘ with them too); off, Enter breaks it and ⌘Enter
     * sends, with Shift or Alt as well.
     */
    static List<MessageBox.Key> of(boolean sendOnEnter) {
        List<MessageBox.Key> keys = new ArrayList<>();
        if (sendOnEnter) keys.add(new MessageBox.Key("Enter", SEND));
        keys.add(new MessageBox.Key("Shortcut+Enter", SEND));
        keys.add(new MessageBox.Key("Shift+Enter", NEWLINE));
        keys.add(new MessageBox.Key("Alt+Enter", NEWLINE));
        keys.add(new MessageBox.Key("Shortcut+Shift+Enter", sendOnEnter ? NEWLINE : SEND));
        keys.add(new MessageBox.Key("Shortcut+Alt+Enter", sendOnEnter ? NEWLINE : SEND));
        keys.add(new MessageBox.Key("Up", EDIT_LAST));
        return List.copyOf(keys);
    }
}

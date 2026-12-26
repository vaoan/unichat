package app.unichat.ui;

import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyBindings;
import app.unichat.api.KeyState;
import app.unichat.api.Keys;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.util.Map;

/**
 * The Java window's side of the core's keys ({@link Keys}): a JavaFX key event named as the core names keys, what it
 * does where the keyboard is (in the core's bindings, kept), and how an action's keys are written. What a key does is
 * never decided here.
 */
public final class Shortcuts {
    private static final Map<KeyCode, String> NAMED = Map.ofEntries(Map.entry(KeyCode.ESCAPE, "Esc"), Map.entry(KeyCode.ENTER, "Enter"),
            Map.entry(KeyCode.SPACE, "Space"), Map.entry(KeyCode.TAB, "Tab"), Map.entry(KeyCode.UP, "Up"), Map.entry(KeyCode.DOWN, "Down"),
            Map.entry(KeyCode.LEFT, "Left"), Map.entry(KeyCode.RIGHT, "Right"), Map.entry(KeyCode.HOME, "Home"), Map.entry(KeyCode.END, "End"),
            Map.entry(KeyCode.PAGE_UP, "PageUp"), Map.entry(KeyCode.PAGE_DOWN, "PageDown"), Map.entry(KeyCode.BACK_SPACE, "Backspace"),
            Map.entry(KeyCode.DELETE, "Delete"), Map.entry(KeyCode.CONTEXT_MENU, "Menu"), Map.entry(KeyCode.PLUS, "+"), Map.entry(KeyCode.ADD, "+"),
            Map.entry(KeyCode.MINUS, "-"), Map.entry(KeyCode.SUBTRACT, "-"), Map.entry(KeyCode.EQUALS, "="), Map.entry(KeyCode.COMMA, ","),
            Map.entry(KeyCode.BACK_QUOTE, "`"), Map.entry(KeyCode.LESS, "<"));

    private static final Object KEPT = new Object();
    /** The keys as the core answered them, kept until it says they changed: a key pressed costs the core no call. */
    private static @org.jspecify.annotations.Nullable Keys keptFrom; // guarded by KEPT
    private static @org.jspecify.annotations.Nullable KeyBindings kept; // guarded by KEPT
    /** One instance: what the core is given to say its keys changed, taken away as given. */
    @SuppressWarnings("UnnecessaryLambda")
    private static final Runnable CHANGED = () -> {
        synchronized (KEPT) {
            kept = null;
        }
    };

    private Shortcuts() {}

    /** {@code "K"}: "⌘K" on a Mac, "Ctrl+K" everywhere else. */
    public static String key(String key) {
        return KeyNames.key(key);
    }

    /** Text size: bigger, smaller, back to normal. */
    public static String zoomKeys() {
        return KeyNames.zoomKeys();
    }

    /** {@code action}'s keys as this computer writes them ("⌘K"), as the core says; "" for none. */
    public static String keysOf(KeyAction action) {
        return Core.keys().keysOf(action);
    }

    /** What {@code e} does where the keyboard is ({@code state}, and whether the key types a character), as the core says. */
    public static KeyAction action(KeyEvent e, KeyState state) {
        KeyState s = state;
        if (types(e.getText())) {
            java.util.Set<KeyState.Flag> flags = java.util.EnumSet.of(KeyState.Flag.TYPES);
            flags.addAll(state.flags());
            s = new KeyState(state.zone(), flags);
        }
        return bindings().action(name(e), s);
    }

    /** The core's keys ({@code Core.keys()}), asked once and again only after the core says they changed or another core is set. */
    static KeyBindings bindings() {
        Keys now = Core.keys();
        synchronized (KEPT) {
            KeyBindings k = kept;
            if (now == keptFrom && k != null) return k;
            if (now != keptFrom) {
                Keys was = keptFrom;
                if (was != null) was.removeChangeListener(CHANGED);
                now.addChangeListener(CHANGED);
                keptFrom = now;
            }
            k = now.bindings();
            kept = k;
            return k;
        }
    }

    /** Letters, digits and signs; not space or Enter (they press the focused button or open a message's menu). */
    static boolean types(@org.jspecify.annotations.Nullable String text) {
        return text != null && !text.isBlank() && text.codePoints().noneMatch(Character::isISOControl);
    }

    /** {@code e} named as the core names keys ({@code "Shortcut+Shift+U"}, {@code "Alt+Up"}, {@code "Esc"}). */
    public static String name(KeyEvent e) {
        return name(e.getCode(), e.getText(), e.isShortcutDown(), e.isControlDown(), e.isMetaDown(), e.isAltDown(), e.isShiftDown(), Os.mac());
    }

    /**
     * The same from its parts: ⌘ is the shortcut on a Mac ({@code mac}), Ctrl everywhere else; the other of the two is
     * named only without the shortcut (an event with both, as tests and some keyboards send, is the shortcut's).
     */
    static String name(KeyCode code, String text, boolean shortcut, boolean ctrl, boolean meta, boolean alt, boolean shift, boolean mac) {
        StringBuilder out = new StringBuilder();
        if (shortcut) out.append(Keys.SHORTCUT);
        if (ctrl && !shortcut) out.append("Ctrl+");
        if (meta && !shortcut) out.append("Meta+");
        if (alt) out.append("Alt+");
        if (shift) out.append("Shift+");
        return out.append(keyOf(code, text)).toString();
    }

    private static String keyOf(KeyCode code, String text) {
        String named = NAMED.get(code);
        if (named != null) return named;
        if (code.isLetterKey() || code.isFunctionKey()) return code.getName();
        if (code.isDigitKey()) return code.getName().substring(code.getName().length() - 1);
        return types(text) && text.codePointCount(0, text.length()) == 1 ? text : code.getName();
    }
}

package app.unichat.ui;

import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyBindings;
import app.unichat.api.KeyState;
import app.unichat.api.Keys;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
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

    /**
     * The keys as the core answered them ({@code bindings} null once it said they changed) and whose they are: a key
     * pressed costs the core no call. No lock: the core tells a change under the settings' lock, and asking it for the
     * keys takes that lock (or the wire), so neither waits for the other.
     */
    private record Kept(@org.jspecify.annotations.Nullable Keys from, @org.jspecify.annotations.Nullable KeyBindings bindings) {}

    private static final java.util.concurrent.atomic.AtomicReference<Kept> KEPT = new java.util.concurrent.atomic.AtomicReference<>(new Kept(null, null));
    /** One instance: what the core is given to say its keys changed, taken away as given. */
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeChangeListener takes away what addChangeListener added
    private static final Runnable CHANGED = () -> KEPT.updateAndGet(k -> new Kept(k.from(), null));

    private Shortcuts() {}

    /** {@code "K"}: "⌘K" on a Mac, "Ctrl+K" everywhere else. */
    public static String key(String key) {
        return KeyNames.key(key);
    }

    /** {@code action}'s keys as this computer writes them ("⌘K"), as the core says; "" for none. */
    public static String keysOf(KeyAction action) {
        return Core.keys().keysOf(action);
    }

    /** Every key of {@code action}'s binding ({@code "Enter / Space / Menu"}), as this computer writes them; "" for none. */
    public static String allKeysOf(KeyAction action) {
        return String.join(" / ", bindings().keysOf(action).stream().map(k -> KeyNames.shown(k, Os.mac())).toList());
    }

    /** What {@code e} does where the keyboard is ({@code state}, and whether the key types a character), as the core says. */
    public static KeyAction action(KeyEvent e, KeyState state) {
        KeyState s = state;
        if (types(e.getText())) {
            java.util.Set<KeyState.Flag> flags = java.util.EnumSet.of(KeyState.Flag.TYPES);
            flags.addAll(state.flags());
            s = new KeyState(state.zone(), flags);
        }
        KeyBindings kept = bindings();
        KeyAction a = kept.action(name(e), s);
        if (a != KeyAction.NONE) return a;
        String typed = typed(e.getCode(), e.getText(), e.isShortcutDown(), e.isControlDown(), e.isMetaDown(), e.isAltDown(), e.isShiftDown(), Os.mac());
        return typed == null ? a : kept.action(typed, s);
    }

    /**
     * A punctuation key a layout puts under Shift, named by the character it typed when its key's name means nothing
     * ({@link #action} tries it second): "=" is Shift+0 on a Spanish keyboard, "." Shift+; on a French one, ">"
     * Shift+. on a US one. The shortcut, Ctrl, the Windows key and Alt as {@link #name}; Shift left out, the character
     * says it. Null for anything else: no Shift, a letter or a digit (⌘⇧E is never ⌘E), nothing typed.
     */
    static @org.jspecify.annotations.Nullable String typed(KeyCode code, String text, boolean shortcut, boolean ctrl, boolean meta,
                                                           boolean alt, boolean shift, boolean mac) {
        if (!shift || !types(text) || text.codePointCount(0, text.length()) != 1 || Character.isLetterOrDigit(text.codePointAt(0))) {
            return null;
        }
        String typed = name(KeyCode.UNDEFINED, text, shortcut, ctrl, meta, alt, false, mac);
        return typed.equals(name(code, text, shortcut, ctrl, meta, alt, shift, mac)) ? null : typed;
    }

    /** The core's keys ({@code Core.keys()}), asked once and again only after the core says they changed or another core is set. */
    @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_RUNTIMEEXCEPTION", justification = "the failure to follow the keys is thrown again once they're no longer marked followed")
    static KeyBindings bindings() {
        Keys now = Core.keys();
        Kept k = KEPT.get();
        KeyBindings b = k.bindings();
        if (now == k.from() && b != null) return b;
        if (now != k.from()) {
            Kept fresh = new Kept(now, null);
            if (KEPT.compareAndSet(k, fresh)) { // this press moves the listener; another that raced it found it moved
                Keys was = k.from();
                if (was != null) LetGo.quietly("the keys' listener", () -> was.removeChangeListener(CHANGED)); // its core may be gone
                try {
                    now.addChangeListener(CHANGED);
                } catch (RuntimeException e) {
                    var _ = KEPT.compareAndSet(fresh, new Kept(null, null)); // not followed: the next press tries again, never keeps keys it can't hear change
                    throw e;
                }
            }
            return bindings();
        }
        b = now.bindings();
        var _ = KEPT.compareAndSet(k, new Kept(now, b)); // not kept if a change was told meanwhile: the next press asks again
        return b;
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

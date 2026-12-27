package app.unichat.api;

import java.util.List;

/**
 * Every keyboard shortcut, for every window: which action a key does where the keyboard is, how an action's keys are
 * written on this computer (⌘K or Ctrl+K), and the table a person reads (Ajustes → Atajos). A window names the key
 * pressed as {@code docs/PROTOCOL.md} says ({@code "Shortcut+Shift+U"}, {@code "Alt+Up"}, {@code "Esc"}, {@code "r"}…),
 * says where its keyboard is, and does what the answer names; a window with no keyboard only shows the table.
 */
public interface Keys {
    /** The core's name of the key that both ⌘ on a Mac and Ctrl elsewhere are. */
    String SHORTCUT = "Shortcut+";

    /** A row of the table: the keys as this computer writes them, and what they do. */
    record Row(String keys, String what) {}

    /** What {@code key} does in {@code state}; {@link KeyAction#NONE} for nothing ({@code bindings().action}). */
    KeyAction action(String key, KeyState state);

    /** Every key as data, for a window to keep and look keys up in itself until {@link #addChangeListener} says. */
    KeyBindings bindings();

    /** {@code l} hears that {@link #bindings} changed (Enter's setting), on any thread. */
    void addChangeListener(Runnable l);

    /** {@code l} hears nothing more. */
    void removeChangeListener(Runnable l);

    /** {@code action}'s key as this computer writes it ({@code "⌘K"}), for a hint, a tooltip or a menu; "" for none. */
    String keysOf(KeyAction action);

    /**
     * Every key of {@code action} as this computer writes them, in this language ({@code "Enter o Espacio o Menú"}), for
     * a help that names them all; "" for none.
     */
    String allKeysOf(KeyAction action);

    /** Every shortcut, in the order a person reads them. */
    List<Row> table();

    /** The zoom keys as this computer writes them ({@code "⌘+ / ⌘- / ⌘0"}), for a page's help. */
    String zoomKeys();

    /** What sends while Enter starts a new line ({@code "⌘Enter"}), whatever the setting is now. */
    String sendsWithoutEnter();

    /** No keys at all (until the core's are set). */
    Keys NONE = new Keys() {
        @Override public KeyAction action(String key, KeyState state) { return KeyAction.NONE; }

        @Override public String keysOf(KeyAction action) { return ""; }

        @Override public String allKeysOf(KeyAction action) { return ""; }

        @Override public List<Row> table() { return List.of(); }

        @Override public String zoomKeys() { return ""; }

        @Override public String sendsWithoutEnter() { return ""; }

        @Override public KeyBindings bindings() { return KeyBindings.NONE; }

        @Override public void addChangeListener(Runnable l) { /* no keys: none ever change */ }

        @Override public void removeChangeListener(Runnable l) { /* none was kept */ }
    };
}

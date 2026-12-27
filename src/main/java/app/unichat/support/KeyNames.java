package app.unichat.support;

import java.util.List;
import java.util.Map;

/** How this computer's keys are written on screen: ⌘ on a Mac, Ctrl everywhere else. */
public final class KeyNames {
    /** The modifiers of a key's core name, in the order they're named ({@code "Shortcut+Ctrl+Meta+Alt+Shift+K"}). */
    private static final String[] MODIFIERS = {"Shortcut+", "Ctrl+", "Meta+", "Alt+", "Shift+"};
    private static final Map<String, String> GLYPHS = Map.of("Up", "↑", "Down", "↓", "Left", "←", "Right", "→", "-", "−");
    /** Keys with a word for a name, written in the person's language ({@code keys.Space}: "Espacio"…). */
    private static final List<String> WORDS = List.of("Space", "Menu", "PageUp", "PageDown", "Home", "End");

    private KeyNames() {}

    /** {@code "K"}: "⌘K" on a Mac, "Ctrl+K" everywhere else. */
    public static String key(String key) {
        return (Os.mac() ? "⌘" : "Ctrl+") + key;
    }

    /**
     * A key's core name ({@code "Shortcut+Shift+U"}, {@code "Alt+Up"}) as a person reads it: on a Mac as macOS writes
     * it ({@code "⇧⌘U"}, {@code "⌥↑"}), elsewhere with words ({@code "Ctrl+Shift+U"}, {@code "Alt+↑"}); a key named
     * by a word in the person's language ({@code "Espacio"}).
     */
    public static String shown(String name, boolean mac) {
        boolean[] held = new boolean[MODIFIERS.length];
        String rest = name;
        for (int i = 0; i < MODIFIERS.length; i++) {
            if (rest.startsWith(MODIFIERS[i]) && rest.length() > MODIFIERS[i].length()) {
                held[i] = true;
                rest = rest.substring(MODIFIERS[i].length());
            }
        }
        String key = WORDS.contains(rest) ? I18n.t("keys." + rest) : GLYPHS.getOrDefault(rest, rest);
        StringBuilder out = new StringBuilder();
        if (mac) {
            if (held[1]) out.append('⌃');
            if (held[3]) out.append('⌥');
            if (held[4]) out.append('⇧');
            if (held[0] || held[2]) out.append('⌘');
            return out.append(key).toString();
        }
        if (held[0] || held[1]) out.append("Ctrl+");
        if (held[2]) out.append("Win+");
        if (held[3]) out.append("Alt+");
        if (held[4]) out.append("Shift+");
        return out.append(key).toString();
    }
}

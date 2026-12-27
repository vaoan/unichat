package app.unichat.api;

import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;

import java.util.List;
import java.util.Set;

/**
 * The core's keys as plain data ({@link Keys#bindings}): every shortcut in the order they're tried, the first that fits
 * winning. A window may keep it and look a key up itself ({@link #action}), asking for it again only when the core says
 * it changed ({@link Keys#addChangeListener}); what fits is only what each binding says.
 */
public record KeyBindings(List<Binding> bindings) {
    /** A binding's key that is any key pressed without the shortcut, Ctrl or the Windows key. */
    public static final String ANY_PLAIN = "*";
    /** No keys at all. */
    public static final KeyBindings NONE = new KeyBindings(List.of());

    public KeyBindings {
        bindings = List.copyOf(bindings);
    }

    /**
     * One shortcut: its keys (the first is the one shown), what it does, the zones it works in, and what must and
     * mustn't be true there.
     */
    public record Binding(List<String> keys, KeyAction action, Set<Zone> zones, Set<Flag> needs, Set<Flag> refuses) {
        public Binding { // copies: what a window reads can't change the core's map
            keys = List.copyOf(keys);
            zones = Set.copyOf(zones);
            needs = Set.copyOf(needs);
            refuses = Set.copyOf(refuses);
        }

        /** Whether {@code key}, pressed where the keyboard is ({@code s}), is this one. */
        public boolean fits(String key, KeyState s) {
            boolean named = keys.contains(key) || (keys.contains(ANY_PLAIN) && plain(key));
            return named && zones.contains(s.zone()) && s.flags().containsAll(needs) && refuses.stream().noneMatch(s::has);
        }

        private static boolean plain(String key) {
            return !key.startsWith(Keys.SHORTCUT) && !key.startsWith("Ctrl+") && !key.startsWith("Meta+");
        }
    }

    /**
     * {@code action}'s keys in the first binding that does it ({@code Enter, Space, Menu}; the first is the one hints
     * show); none for none, nor for typing, which has no key of its own.
     */
    public List<String> keysOf(KeyAction action) {
        for (Binding b : bindings) if (b.action() == action && !b.keys().contains(ANY_PLAIN)) return b.keys();
        return List.of();
    }

    /** What {@code key} does in {@code state}; {@link KeyAction#NONE} for nothing. */
    public KeyAction action(String key, KeyState state) {
        for (Binding b : bindings) if (b.fits(key, state)) return b.action();
        return KeyAction.NONE;
    }
}

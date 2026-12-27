package app.unichat.ui;

import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyBindings;
import app.unichat.api.KeyState;
import app.unichat.api.Keys;
import app.unichat.service.KeyMap;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;

import java.util.List;
import java.util.Map;

/**
 * The core's real keys with some moved to others ({@code "R"} now named {@code "Y"}): a window that asks the core
 * which key does what follows them, one that reads the key itself doesn't. {@link app.unichat.RealCoreRoles} puts the
 * real keys back before the next test.
 */
public final class MovedKeys implements Keys {
    private static final Keys REAL = KeyMap.ROLE;
    private final Map<String, String> moves;

    private MovedKeys(Map<String, String> moves) {
        this.moves = Map.copyOf(moves);
    }

    /** The core's keys from now on, each of {@code moves}' keys named as its value. */
    public static void use(Map<String, String> moves) {
        Core.use(new MovedKeys(moves));
    }

    @Override
    public KeyBindings bindings() {
        return new KeyBindings(REAL.bindings().bindings().stream()
                .map(b -> new KeyBindings.Binding(b.keys().stream().map(k -> moves.getOrDefault(k, k)).toList(), b.action(), b.zones(),
                        b.needs(), b.refuses()))
                .toList());
    }

    @Override
    public KeyAction action(String key, KeyState state) {
        return bindings().action(key, state);
    }

    @Override
    public String keysOf(KeyAction action) {
        for (KeyBindings.Binding b : bindings().bindings()) {
            if (b.action() == action && !b.keys().contains(KeyBindings.ANY_PLAIN)) return KeyNames.shown(b.keys().getFirst(), Os.mac());
        }
        return "";
    }

    @Override public List<Row> table() { return REAL.table(); }

    @Override public String zoomKeys() { return REAL.zoomKeys(); }

    @Override public String sendsWithoutEnter() { return REAL.sendsWithoutEnter(); }

    @Override public void addChangeListener(Runnable l) { REAL.addChangeListener(l); }

    @Override public void removeChangeListener(Runnable l) { REAL.removeChangeListener(l); }
}

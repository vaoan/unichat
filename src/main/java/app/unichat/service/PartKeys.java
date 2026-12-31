package app.unichat.service;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyBindings.Binding;
import app.unichat.api.KeyState.Flag;
import app.unichat.api.KeyState.Zone;
import app.unichat.api.Keys;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The keys of a window's parts that have their own ({@link KeyMap} adds them): picking messages in the timeline, one of
 * many to choose and the search over them, the forward sheet, the voice bar, a picture's viewer and a video's player.
 * Each part's zone is its own, so none takes another's keys.
 */
final class PartKeys {
    private static final Set<Flag> NO_FLAGS = EnumSet.noneOf(Flag.class);

    /** Every part's keys, in the order they're tried. */
    static final List<Binding> BINDINGS = of();

    private PartKeys() {}

    private static List<Binding> of() {
        List<Binding> b = new ArrayList<>();
        // The timeline while it picks messages (its other keys refuse PICKING).
        b.add(needs(Zone.TIMELINE, Flag.PICKING, KeyAction.END_PICKING, "Esc"));
        b.add(needs(Zone.TIMELINE, Flag.PICKING, KeyAction.PICK, "Space", "Enter"));
        b.add(needs(Zone.TIMELINE, Flag.PICKING, KeyAction.PICK_RANGE, "Shift+Space", "Shift+Enter"));
        b.add(in(Zone.TIMELINE, KeyAction.TOWARDS_OLDER, "PageUp", "Home", "Up"));
        // One of many to choose, and the search above them.
        b.add(in(Zone.CHOICE, KeyAction.CHOOSE, "Space", "Enter"));
        b.add(in(Zone.CHOICE, KeyAction.MOVE_UP, "Up"));
        b.add(in(Zone.CHOICE, KeyAction.MOVE_DOWN, "Down"));
        b.add(in(Zone.CHOICE, KeyAction.MOVE_LEFT, "Left"));
        b.add(in(Zone.CHOICE, KeyAction.MOVE_RIGHT, "Right"));
        b.add(in(Zone.SEARCH, KeyAction.TO_LIST, "Down"));
        b.add(needs(Zone.SEARCH, Flag.HAS_TEXT, KeyAction.CHOOSE, "Enter")); // the first found
        b.add(needs(Zone.SEARCH, Flag.LISTS_ALL, KeyAction.CHOOSE, "Enter")); // nothing written: the first of all it lists
        b.add(in(Zone.SHEET, KeyAction.SEND, Keys.SHORTCUT + "Enter")); // Enter alone chooses a chat
        b.add(in(Zone.VOICE, KeyAction.DISCARD, "Esc"));
        viewer(b);
        video(b);
        return List.copyOf(b);
    }

    private static void viewer(List<Binding> b) {
        b.add(in(Zone.VIEWER, KeyAction.CLOSE, "Esc"));
        b.add(in(Zone.VIEWER, KeyAction.FULL_SCREEN, letter("F")));
        b.add(refuses(Zone.VIEWER, Flag.ZOOMED, KeyAction.PREVIOUS, "Left")); // zoomed in, the arrows move the picture
        b.add(refuses(Zone.VIEWER, Flag.ZOOMED, KeyAction.NEXT, "Right"));
        b.add(in(Zone.VIEWER, KeyAction.PREVIOUS, "PageUp"));
        b.add(in(Zone.VIEWER, KeyAction.NEXT, "PageDown"));
        b.add(in(Zone.VIEWER, KeyAction.FIRST, "Home"));
        b.add(in(Zone.VIEWER, KeyAction.LAST, "End"));
        b.add(in(Zone.VIEWER, KeyAction.PAN_LEFT, "Left"));
        b.add(in(Zone.VIEWER, KeyAction.PAN_RIGHT, "Right"));
        b.add(in(Zone.VIEWER, KeyAction.PAN_UP, "Up"));
        b.add(in(Zone.VIEWER, KeyAction.PAN_DOWN, "Down"));
        b.add(in(Zone.VIEWER, KeyAction.PICTURE_BIGGER, "+", "=")); // by what they type: Shift+= on a US keyboard is "+"
        b.add(in(Zone.VIEWER, KeyAction.PICTURE_SMALLER, "-"));
        b.add(in(Zone.VIEWER, KeyAction.FIT, "0"));
        b.add(in(Zone.VIEWER, KeyAction.ACTUAL_SIZE, "1"));
        b.add(in(Zone.VIEWER, KeyAction.ROTATE, letter("R")));
    }

    private static void video(List<Binding> b) {
        b.add(in(Zone.VIDEO, KeyAction.CLOSE, "Esc"));
        b.add(refuses(Zone.VIDEO, Flag.ON_BUTTON, KeyAction.PLAY_PAUSE, "Space")); // a focused button keeps Space
        b.add(in(Zone.VIDEO, KeyAction.PLAY_PAUSE, letter("K")));
        // A focused (horizontal) slider keeps ← and →; its ↑ and ↓ only move the focus, so they stay the player's.
        b.add(refuses(Zone.VIDEO, Flag.ON_SLIDER, KeyAction.SEEK_BACK, "Left"));
        b.add(refuses(Zone.VIDEO, Flag.ON_SLIDER, KeyAction.SEEK_FORWARD, "Right"));
        b.add(in(Zone.VIDEO, KeyAction.LOUDER, "Up"));
        b.add(in(Zone.VIDEO, KeyAction.QUIETER, "Down"));
        b.add(in(Zone.VIDEO, KeyAction.SKIP_BACK, letter("J")));
        b.add(in(Zone.VIDEO, KeyAction.SKIP_FORWARD, letter("L")));
        b.add(in(Zone.VIDEO, KeyAction.MUTE, letter("M")));
        b.add(in(Zone.VIDEO, KeyAction.FULL_SCREEN, letter("F")));
        // By what they type (Shortcuts.typed): > is Shift+. on a US keyboard, Shift+< on a Spanish one, AltGr+… on others.
        b.add(in(Zone.VIDEO, KeyAction.FASTER, ">"));
        b.add(in(Zone.VIDEO, KeyAction.SLOWER, "<"));
        b.add(in(Zone.VIDEO, KeyAction.FRAME_NEXT, "."));
        b.add(in(Zone.VIDEO, KeyAction.FRAME_PREVIOUS, ","));
        b.add(in(Zone.VIDEO, KeyAction.TO_START, "Home"));
        b.add(in(Zone.VIDEO, KeyAction.TO_END, "End"));
        for (int tenths = 0; tenths <= 9; tenths++) b.add(in(Zone.VIDEO, KeyAction.seek(tenths), String.valueOf(tenths))); // that many tenths in
    }

    /** {@code key} with Shift or without. */
    private static String[] letter(String key) {
        return new String[] {key, "Shift+" + key};
    }

    private static Binding in(Zone zone, KeyAction a, String... keys) {
        return new Binding(List.of(keys), a, EnumSet.of(zone), NO_FLAGS, NO_FLAGS);
    }

    private static Binding needs(Zone zone, Flag needs, KeyAction a, String... keys) {
        return new Binding(List.of(keys), a, EnumSet.of(zone), EnumSet.of(needs), NO_FLAGS);
    }

    private static Binding refuses(Zone zone, Flag refuses, KeyAction a, String... keys) {
        return new Binding(List.of(keys), a, EnumSet.of(zone), NO_FLAGS, EnumSet.of(refuses));
    }
}

package app.unichat.api;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where a window's keyboard is when a key is pressed, as the window says it: the zone that has the focus, and what is
 * true there. What a key does there is the core's ({@link Keys#action}).
 */
public record KeyState(Zone zone, Set<Flag> flags) {
    /** The part of the window with the focus. */
    public enum Zone {
        /** The rail of networks. */ RAIL,
        /** The chat list. */ LIST,
        /** The open chat's messages. */ TIMELINE,
        /** The message box. */ COMPOSER,
        /** The side panel. */ PANEL,
        /** A search box (it has a clear button). */ SEARCH,
        /** Any other box that takes text. */ TEXT,
        /** Anything else: a button, a sheet, another window. */ OTHER,
        /** One of many to choose: a chat to forward to, a picture, an emoji. */ CHOICE,
        /** A sheet that sends (forwarding), wherever in it. */ SHEET,
        /** The voice note's bar while it records. */ VOICE,
        /** A picture's viewer. */ VIEWER,
        /** A video's player. */ VIDEO
    }

    /** What is true where the keyboard is. */
    public enum Flag {
        /** A chat is open. */ CHAT_OPEN,
        /** Something is drawn over the window (a sheet, the command bar). */ OVERLAY_OPEN,
        /** The focused box has text. */ HAS_TEXT,
        /** The message box replies to or edits a message. */ REPLYING,
        /** The key types a character (a letter, a digit, a sign; not a space). */ TYPES,
        /** The timeline picks several messages (Space picks, Esc ends). */ PICKING,
        /** The picture is bigger than its place: the arrows move it, not to the next. */ ZOOMED,
        /** The focus is on a button: Space and Enter press it. */ ON_BUTTON,
        /** The focus is on a slider: the arrows move it. */ ON_SLIDER,
        /** A search that lists everything with nothing written (the emoji's): Enter takes the first shown. */ LISTS_ALL
    }

    public KeyState {
        flags = flags.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(flags));
    }

    /** {@code zone} with {@code flags}. */
    public static KeyState of(Zone zone, Flag... flags) {
        return new KeyState(zone, Set.of(flags));
    }

    /** Whether {@code f} is true here. */
    public boolean has(Flag f) { return flags.contains(f); }
}

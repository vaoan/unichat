package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * One item of a menu as the core draws it: its id (the core's, opaque to a window), its label, whether it can be chosen,
 * its tick, whether it destroys something, a line before it, the question it asks first and its own items (a submenu).
 */
public record MenuItem(String id, String label, boolean enabled, Check check, boolean danger, boolean separatorBefore,
                       @Nullable Ask ask, List<MenuItem> items) {
    /** An item's tick: none, ticked, or one that could be. */
    public enum Check { NONE, ON, OFF }

    /**
     * What an item asks before it's done: the question, a field's prompt (null for a plain yes or no) with its first
     * text, the answers' labels and whether saying yes destroys something.
     */
    public record Ask(String question, @Nullable String field, String initial, String confirm, String cancel, boolean danger) {}

    /** The item named {@code id} in {@code items} or any submenu of theirs, or null. */
    public static @Nullable MenuItem find(List<MenuItem> items, String id) {
        for (MenuItem i : items) {
            MenuItem found = i.id().equals(id) ? i : find(i.items(), id);
            if (found != null) return found;
        }
        return null;
    }
}

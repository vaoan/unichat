package app.unichat.service.compose;

import app.unichat.api.MessageBox;
import app.unichat.model.RoomFeatures;
import app.unichat.model.TextFormat;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The formats a chat's network shows (its bridge's {@code formatting} feature), with their keys from the core's map
 * ({@code service/KeyMap}: ⌘B, ⌘U and ⌘⇧X; italic has none, ⌘I writes with AI).
 */
final class BoxFormats {
    private BoxFormats() {}

    /** {@code f}'s key in the core's map ({@link app.unichat.api.Keys}), or "" for none. */
    static String combo(TextFormat f) {
        app.unichat.api.KeyAction action = switch (f) {
            case BOLD -> app.unichat.api.KeyAction.BOLD;
            case UNDERLINE -> app.unichat.api.KeyAction.UNDERLINE;
            case STRIKE -> app.unichat.api.KeyAction.STRIKE;
            default -> null; // italic's key writes with AI; the rest have none
        };
        List<String> keys = action == null ? List.of() : app.unichat.api.Core.keys().bindings().keysOf(action);
        return keys.isEmpty() ? "" : keys.getFirst();
    }

    /** The formats {@code features} shows (null: no chat, none). */
    static List<MessageBox.Format> of(@Nullable RoomFeatures features) {
        if (features == null) return List.of();
        List<MessageBox.Format> out = new ArrayList<>();
        for (TextFormat t : TextFormat.values()) {
            if (features.formats(t)) out.add(new MessageBox.Format(t.name(), I18n.t("composer.format." + t.name().toLowerCase(Locale.ROOT)), combo(t)));
        }
        return List.copyOf(out);
    }

    /** {@code formatId} on {@code text} between {@code from} and {@code to}; unchanged when {@code features} doesn't show it. */
    static MessageBox.FormatEdit apply(@Nullable RoomFeatures features, String formatId, String text, int from, int to) {
        TextFormat f;
        try {
            f = TextFormat.valueOf(formatId);
        } catch (IllegalArgumentException e) {
            return new MessageBox.FormatEdit(text, from, to);
        }
        int start = Math.max(0, Math.min(from, text.length()));
        int end = Math.max(start, Math.min(to, text.length()));
        if (features != null && !features.formats(f)) return new MessageBox.FormatEdit(text, start, end);
        TextFormat.Edit e = f.apply(text, start, end);
        return new MessageBox.FormatEdit(e.text(), e.from(), e.to());
    }
}
